package com.experio.core.outbox;

import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

class OutboxPropertiesTest {

    private final OutboxProperties properties = new OutboxProperties(
            OutboxTransport.LOG, Duration.ofSeconds(35), Duration.ofSeconds(1), 100, 20, Duration.ofSeconds(1), Duration.ofMinutes(5), Duration.ofDays(7), "0 0 * * * *");

    @Test
    void backoff_doublesWithEveryFailure() {
        assertThat(properties.backoffAfter(1)).isEqualTo(Duration.ofSeconds(1));
        assertThat(properties.backoffAfter(2)).isEqualTo(Duration.ofSeconds(2));
        assertThat(properties.backoffAfter(3)).isEqualTo(Duration.ofSeconds(4));
        assertThat(properties.backoffAfter(9)).isEqualTo(Duration.ofSeconds(256));
    }

    @Test
    void backoff_isCappedAndNeverOverflows() {
        assertThat(properties.backoffAfter(10)).isEqualTo(Duration.ofMinutes(5)); // 512s > 300s
        assertThat(properties.backoffAfter(1_000)).isEqualTo(Duration.ofMinutes(5));
        assertThat(properties.backoffAfter(Integer.MAX_VALUE)).isEqualTo(Duration.ofMinutes(5));
    }
}
