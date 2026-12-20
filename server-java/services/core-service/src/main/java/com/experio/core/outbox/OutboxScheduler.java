package com.experio.core.outbox;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Only the triggers. The logic lives in {@link OutboxRelay}, which tests call directly; scheduling
 * itself is switched off in tests (see {@code SchedulingConfig}) so nothing runs in the background.
 * <p>
 * {@code fixedDelay} (not {@code fixedRate}): the next run starts a full interval after the previous
 * one FINISHED, so runs never overlap or pile up when one is slow.
 */
@Component
class OutboxScheduler {

    private final OutboxRelay relay;

    OutboxScheduler(OutboxRelay relay) {
        this.relay = relay;
    }

    @Scheduled(fixedDelayString = "${experio.outbox.poll-interval}")
    void relay() {
        // Drain the backlog quickly after an outage instead of one batch per interval
        while (relay.publishPending() > 0) {
            if (Thread.currentThread().isInterrupted()) {
                return; // shutting down
            }
        }
    }

    // Safe on several instances at once: the DELETE is idempotent, so no distributed lock (ShedLock) is needed
    @Scheduled(cron = "${experio.outbox.cleanup-cron}")
    void cleanup() {
        relay.deleteExpired();
    }
}
