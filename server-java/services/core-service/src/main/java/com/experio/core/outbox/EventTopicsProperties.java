package com.experio.core.outbox;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;

/**
 * Shape of the topics core-service creates at startup.
 *
 * @param partitions        upper limit of parallel consumers in one consumer group; can be raised later
 *                          but never lowered, and raising it changes which partition a key maps to
 * @param replicationFactor copies of every partition: 1 on a single dev broker, 3 in production
 * @param retention         how long Kafka keeps events (consumers can re-read within this window)
 */
@Validated
@ConfigurationProperties(prefix = "experio.kafka.topics")
public record EventTopicsProperties(
        @Min(1) int partitions,
        @Min(1) short replicationFactor,
        @NotNull Duration retention
) {

    /**
     * With {@code acks=all}, a write succeeds only when this many replicas have it. One less than the
     * replication factor: with 3 copies, one broker may be down and writes still succeed, and every
     * acknowledged event exists on at least 2 brokers.
     */
    int minInSyncReplicas() {
        return Math.max(1, replicationFactor - 1);
    }
}
