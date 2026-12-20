package com.experio.core.outbox;

import java.time.Instant;
import java.util.UUID;

/**
 * What leaves the service: the envelope (metadata) plus the JSON payload.
 * In Kafka: key = {@code aggregateId}, value = {@code payload}, the rest travels as headers.
 *
 * @param traceParent W3C trace context of the request that wrote the event (null when not traced);
 *                    see {@link OutboxTracing}
 */
public record OutboxMessage(
        UUID eventId,
        String eventType,
        String aggregateType,
        UUID aggregateId,
        Instant occurredAt,
        String payload,
        String traceParent
) {
}
