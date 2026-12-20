package com.experio.core.outbox;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.binder.MeterBinder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;

/**
 * The outbox backlog as gauges: the numbers to alert on when events stop flowing (broker down,
 * relay stuck), which no request metric would show.
 * <ul>
 *   <li>{@code experio.outbox.pending}: events waiting to be published</li>
 *   <li>{@code experio.outbox.oldest.pending.age}: how long the oldest of them has waited. The best
 *       alert signal: a busy but healthy outbox has many events, all of them young.</li>
 *   <li>{@code experio.outbox.parked}: events that gave up after max attempts and need a human</li>
 * </ul>
 * A gauge is read when Prometheus scrapes. One query answers all three, and its result is reused for
 * a few seconds, so several scrapers (or a fast scrape interval) cannot load the database.
 */
@Component
class OutboxMetrics implements MeterBinder {

    private static final Logger log = LoggerFactory.getLogger(OutboxMetrics.class);
    private static final Duration CACHE_FOR = Duration.ofSeconds(5);
    private static final Snapshot UNKNOWN = new Snapshot(Double.NaN, Double.NaN, Double.NaN);

    private final JdbcTemplate jdbc;
    private final Clock clock;
    private Snapshot snapshot = UNKNOWN;
    private Instant takenAt = Instant.MIN;

    OutboxMetrics(JdbcTemplate jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    record Snapshot(double pending, double oldestPendingAgeSeconds, double parked) {
    }

    @Override
    public void bindTo(MeterRegistry registry) {
        Gauge.builder("experio.outbox.pending", this, metrics -> metrics.snapshot().pending())
                .description("Outbox events waiting to be published")
                .register(registry);
        Gauge.builder("experio.outbox.oldest.pending.age", this, metrics -> metrics.snapshot().oldestPendingAgeSeconds())
                .description("Age of the oldest event waiting to be published (0 when none)")
                .baseUnit("seconds")
                .register(registry);
        Gauge.builder("experio.outbox.parked", this, metrics -> metrics.snapshot().parked())
                .description("Outbox events that gave up after the maximum attempts (need a human)")
                .register(registry);
    }

    synchronized Snapshot snapshot() {
        Instant now = clock.instant();
        if (Duration.between(takenAt, now).compareTo(CACHE_FOR) < 0) {
            return snapshot;
        }
        try {
            snapshot = jdbc.queryForObject("""
                            SELECT count(*) FILTER (WHERE published_at IS NULL AND dead_at IS NULL) AS pending,
                                   COALESCE(EXTRACT(EPOCH FROM CAST(? AS timestamptz) - min(occurred_at)
                                       FILTER (WHERE published_at IS NULL AND dead_at IS NULL)), 0) AS oldest_age,
                                   count(*) FILTER (WHERE dead_at IS NOT NULL) AS parked
                            FROM outbox_events
                            """,
                    (rs, rowNum) -> new Snapshot(rs.getDouble("pending"), rs.getDouble("oldest_age"), rs.getDouble("parked")),
                    OffsetDateTime.ofInstant(now, ZoneOffset.UTC));
        } catch (RuntimeException e) {
            // NaN = "unknown": the graph shows a gap instead of a misleading 0 while the database is down
            log.debug("Outbox metrics unavailable: {}", e.toString());
            snapshot = UNKNOWN;
        }
        takenAt = now;
        return snapshot;
    }
}
