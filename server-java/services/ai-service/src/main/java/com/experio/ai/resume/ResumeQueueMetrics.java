package com.experio.ai.resume;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.binder.MeterBinder;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * The resume job queue as a gauge: {@code experio.resume.queue{status="PENDING"|"PROCESSING"}}.
 * PENDING growing while PROCESSING stays at the worker limit means the workers can't keep up (or
 * Gemini is slow); PENDING growing with nothing PROCESSING means the workers are stuck.
 * <p>
 * One query per scrape at most every few seconds (the result is cached briefly).
 */
@Component
class ResumeQueueMetrics implements MeterBinder {

    private static final Duration CACHE_FOR = Duration.ofSeconds(5);

    private final JdbcClient jdbc;
    private final Clock clock;
    private Map<String, Long> counts = Map.of();
    private Instant takenAt = Instant.MIN;

    ResumeQueueMetrics(JdbcClient jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    @Override
    public void bindTo(MeterRegistry registry) {
        for (ResumeAnalysis.Status status : new ResumeAnalysis.Status[]{ResumeAnalysis.Status.PENDING, ResumeAnalysis.Status.PROCESSING}) {
            Gauge.builder("experio.resume.queue", this, metrics -> metrics.count(status.name()))
                    .description("Resume analyses waiting for, or in, a worker")
                    .tag("status", status.name())
                    .register(registry);
        }
    }

    private synchronized double count(String status) {
        Instant now = clock.instant();
        if (Duration.between(takenAt, now).compareTo(CACHE_FOR) >= 0) {
            try {
                counts = jdbc.sql("""
                                SELECT status, count(*) AS n FROM resume_analyses
                                WHERE status IN ('PENDING', 'PROCESSING') GROUP BY status
                                """)
                        .query((rs, rowNum) -> Map.entry(rs.getString("status"), rs.getLong("n")))
                        .list().stream()
                        .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
            } catch (RuntimeException e) {
                counts = null; // unknown: NaN (a gap in the graph) instead of a misleading 0
            }
            takenAt = now;
        }
        return counts == null ? Double.NaN : counts.getOrDefault(status, 0L);
    }
}
