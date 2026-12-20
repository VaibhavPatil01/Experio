package com.experio.core.outbox;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;

/**
 * @param transport      where events go: {@code kafka} or {@code log}
 * @param sendTimeout    how long the relay waits for the broker's acknowledgement of one message
 * @param pollInterval   pause between two relay runs (used by {@code @Scheduled}, kept here for validation)
 * @param batchSize      events claimed per run
 * @param maxAttempts    failed sends before an event is parked (dead_at)
 * @param initialBackoff wait after the first failure; doubles with every further failure ...
 * @param maxBackoff     ... up to this cap
 * @param retention      how long published events are kept (for debugging / replay) before deletion
 * @param cleanupCron    when the retention job runs
 */
@Validated
@ConfigurationProperties(prefix = "experio.outbox")
public record OutboxProperties(
        @NotNull OutboxTransport transport,
        @NotNull Duration sendTimeout,
        @NotNull Duration pollInterval,
        @Min(1) @Max(1000) int batchSize,
        @Min(1) int maxAttempts,
        @NotNull Duration initialBackoff,
        @NotNull Duration maxBackoff,
        @NotNull Duration retention,
        @NotBlank String cleanupCron
) {

    /**
     * Exponential backoff: attempt 1 waits {@code initialBackoff}, attempt 2 twice that, and so on,
     * capped at {@code maxBackoff}. Spreads retries out so a broker outage is not hammered every second.
     */
    Duration backoffAfter(int failedAttempts) {
        int exponent = Math.min(Math.max(failedAttempts - 1, 0), 30); // 2^30 already exceeds any sane cap; avoids overflow
        Duration delay = initialBackoff.multipliedBy(1L << exponent);
        return delay.compareTo(maxBackoff) > 0 ? maxBackoff : delay;
    }
}
