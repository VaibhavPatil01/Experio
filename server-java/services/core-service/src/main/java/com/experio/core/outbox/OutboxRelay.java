package com.experio.core.outbox;

import com.experio.core.outbox.OutboxRepository.PendingEvent;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.util.List;

/**
 * Moves pending outbox rows to the broker. Delivery is AT-LEAST-ONCE: if the process dies after the
 * broker accepted a message but before {@code published_at} is committed, the row is sent again on
 * the next run. Consumers therefore de-duplicate on {@code eventId}. (Exactly-once across a database
 * and a broker is not achievable without distributed transactions; at-least-once + idempotent
 * consumers is the industry standard answer.)
 */
@Component
public class OutboxRelay {

    private static final Logger log = LoggerFactory.getLogger(OutboxRelay.class);
    private static final int MAX_ERROR_LENGTH = 1000;

    private final OutboxRepository repository;
    private final OutboxMessageSender sender;
    private final OutboxTracing tracing;
    private final OutboxProperties properties;
    private final TransactionTemplate transactionTemplate;
    private final Clock clock;
    private final Counter published;
    private final Counter failed;
    private final Counter parked;

    OutboxRelay(OutboxRepository repository, OutboxMessageSender sender, OutboxTracing tracing,
                OutboxProperties properties, TransactionTemplate transactionTemplate, Clock clock,
                MeterRegistry meters) {
        this.repository = repository;
        this.sender = sender;
        this.tracing = tracing;
        this.properties = properties;
        this.transactionTemplate = transactionTemplate;
        this.clock = clock;
        // One counter, three outcomes: rate(...) per outcome shows the flow and the failure ratio
        this.published = outcome(meters, "published");
        this.failed = outcome(meters, "failed");
        this.parked = outcome(meters, "parked");
    }

    private static Counter outcome(MeterRegistry meters, String outcome) {
        return Counter.builder("experio.outbox.events")
                .description("Outbox events handled by the relay, by outcome (failed = will be retried, parked = gave up)")
                .tag("outcome", outcome)
                .register(meters);
    }

    /** One relay run with the configured batch size. */
    public int publishPending() {
        return publishPending(properties.batchSize());
    }

    /**
     * Claims up to {@code batchSize} due events (locking them), sends them in order and records the
     * outcome, all in one transaction. Stops at the first failure: when the broker is down every send
     * would fail (and each could wait for a timeout while holding the row locks), so the rest of the
     * batch is simply released untouched for the next run.
     *
     * @return the number of events published
     */
    int publishPending(int batchSize) {
        Integer total = transactionTemplate.execute(status -> {
            List<PendingEvent> batch = repository.claimBatch(batchSize, clock.instant());
            int sent = 0;
            for (PendingEvent event : batch) {
                try {
                    // In the trace of the request that wrote the event, not a new unrelated one
                    tracing.publishInTrace(event.message(), () -> sender.send(event.message()));
                } catch (Exception e) {
                    recordFailure(event, e);
                    break;
                }
                repository.markPublished(event.id(), clock.instant());
                published.increment();
                sent++;
            }
            return sent;
        });
        return total == null ? 0 : total;
    }

    /** Deletes published events older than the retention period. */
    public int deleteExpired() {
        int deleted = repository.deletePublishedBefore(clock.instant().minus(properties.retention()));
        if (deleted > 0) {
            log.info("Deleted {} published outbox events older than {}", deleted, properties.retention());
        }
        return deleted;
    }

    private void recordFailure(PendingEvent event, Exception e) {
        int attempts = event.attempts() + 1;
        String error = truncate(e.toString());
        Instant now = clock.instant();

        if (attempts >= properties.maxAttempts()) {
            repository.markDead(event.id(), attempts, now, error);
            parked.increment();
            // ERROR, not WARN: a parked event is lost to consumers until someone re-queues it
            log.error("Outbox event {} ({}) parked after {} failed attempts: {}",
                    event.message().eventId(), event.message().eventType(), attempts, error);
        } else {
            Instant next = now.plus(properties.backoffAfter(attempts));
            repository.markFailed(event.id(), attempts, next, error);
            failed.increment();
            log.warn("Outbox event {} ({}) failed (attempt {}), retrying at {}: {}",
                    event.message().eventId(), event.message().eventType(), attempts, next, error);
        }
    }

    private static String truncate(String value) {
        return value.length() <= MAX_ERROR_LENGTH ? value : value.substring(0, MAX_ERROR_LENGTH);
    }
}
