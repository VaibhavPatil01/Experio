package com.experio.ai.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;
import java.time.Duration;

/** One injectable clock (UTC): "today" for quotas and every timestamp come from here, so tests can rely on it. */
@Configuration(proxyBeanMethods = false)
public class ClockConfig {

    /**
     * Ticks in microseconds, the precision of a PostgreSQL timestamp. With nanoseconds, a value returned
     * right after an insert would differ from the same value read back from the database.
     */
    @Bean
    Clock clock() {
        return Clock.tick(Clock.systemUTC(), Duration.ofNanos(1_000));
    }
}
