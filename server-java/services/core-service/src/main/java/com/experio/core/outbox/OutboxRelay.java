package com.experio.core.outbox;

import com.experio.core.outbox.OutboxRepository.PendingEvent;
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
    private final OutboxProperties properties;
    private final TransactionTemplate transactionTemplate;
    private final Clock clock;

    OutboxRelay(OutboxRepository repository, OutboxMessageSender sender, OutboxProperties properties,
                TransactionTemplate transactionTemplate, Clock clock) {
        this.repository = repository;
        this.sender = sender;
        this.properties = properties;
        this.transactionTemplate = transactionTemplate;
        this.clock = clock;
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
        Integer published = transactionTemplate.execute(status -> {
            List<PendingEvent> batch = repository.claimBatch(batchSize, clock.instant());
            int sent = 0;
            for (PendingEvent event : batch) {
                try {
                    sender.send(event.message());
                } catch (Exception e) {
                    recordFailure(event, e);
                    break;
                }
                repository.markPublished(event.id(), clock.instant());
                sent++;
            }
            return sent;
        });
        return published == null ? 0 : published;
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
            // ERROR, not WARN: a parked event is lost to consumers until someone re-queues it
            log.error("Outbox event {} ({}) parked after {} failed attempts: {}",
                    event.message().eventId(), event.message().eventType(), attempts, error);
        } else {
            Instant next = now.plus(properties.backoffAfter(attempts));
            repository.markFailed(event.id(), attempts, next, error);
            log.warn("Outbox event {} ({}) failed (attempt {}), retrying at {}: {}",
                    event.message().eventId(), event.message().eventType(), attempts, next, error);
        }
    }

    private static String truncate(String value) {
        return value.length() <= MAX_ERROR_LENGTH ? value : value.substring(0, MAX_ERROR_LENGTH);
    }
}
