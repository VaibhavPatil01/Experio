package com.experio.core.outbox;

import java.time.Instant;
import java.util.UUID;

/**
 * What leaves the service: the envelope (metadata) plus the JSON payload.
 * In Kafka: key = {@code aggregateId}, value = {@code payload}, the rest travels as headers.
 */
public record OutboxMessage(
        UUID eventId,
        String eventType,
        String aggregateType,
        UUID aggregateId,
        Instant occurredAt,
        String payload
) {
}
