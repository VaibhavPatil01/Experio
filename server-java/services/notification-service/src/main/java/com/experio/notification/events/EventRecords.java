package com.experio.notification.events;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.header.Header;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.UUID;

/** Reading the CloudEvents headers ({@code ce_*}) that core-service and ai-service put on their records. */
final class EventRecords {

    private EventRecords() {
    }

    /** e.g. "comment.added.v1"; null if the header is missing. */
    static String type(ConsumerRecord<String, String> record) {
        return header(record, "ce_type");
    }

    /** The producer's event id: the key for de-duplication, so it is required. */
    static UUID eventId(ConsumerRecord<String, String> record) {
        String value = header(record, "ce_id");
        if (value == null) {
            throw new InvalidEventException("Missing ce_id header: the event cannot be de-duplicated");
        }
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException e) {
            throw new InvalidEventException("ce_id is not a UUID: " + value);
        }
    }

    /** Event time from the producer; falls back to "now" so a missing optional header loses nothing. */
    static Instant occurredAt(ConsumerRecord<String, String> record, Clock clock) {
        String value = header(record, "ce_time");
        try {
            return value == null ? clock.instant() : Instant.parse(value);
        } catch (DateTimeParseException e) {
            return clock.instant();
        }
    }

    private static String header(ConsumerRecord<String, String> record, String name) {
        Header header = record.headers().lastHeader(name);
        return header == null ? null : new String(header.value(), StandardCharsets.UTF_8);
    }
}
