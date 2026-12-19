package com.experio.notification;

import java.time.Duration;
import java.time.Instant;
import java.util.function.BooleanSupplier;

import static org.assertj.core.api.Assertions.assertThat;

/** Polls until an asynchronous effect (Kafka consumption, a subscription) becomes visible. */
public final class Await {

    public static final Duration TIMEOUT = Duration.ofSeconds(30);

    private Await() {
    }

    public static void until(BooleanSupplier condition) {
        Instant deadline = Instant.now().plus(TIMEOUT);
        while (!condition.getAsBoolean()) {
            assertThat(Instant.now()).as("condition not met within %s", TIMEOUT).isBefore(deadline);
            try {
                Thread.sleep(50);
            }
            catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(e);
            }
        }
    }
}
