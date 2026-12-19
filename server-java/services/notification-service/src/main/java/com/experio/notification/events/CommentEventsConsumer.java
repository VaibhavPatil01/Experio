package com.experio.notification.events;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.header.Header;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.UUID;

/**
 * Reads core-service's comment events. The CloudEvents headers say what each record is, so the
 * payload is only parsed for types this service understands.
 * <p>
 * Unknown event types are skipped on purpose (forward compatibility): core-service may start
 * publishing new types on this topic at any time, and that must not break or block this consumer.
 */
@Component
class CommentEventsConsumer {

    private static final Logger log = LoggerFactory.getLogger(CommentEventsConsumer.class);

    private final CommentEventHandler handler;
    private final JsonMapper jsonMapper;
    private final Clock clock;

    CommentEventsConsumer(CommentEventHandler handler, JsonMapper jsonMapper, Clock clock) {
        this.handler = handler;
        this.jsonMapper = jsonMapper;
        this.clock = clock;
    }

    // idIsGroup = false: the id only names the listener container; the consumer group stays
    // spring.kafka.consumer.group-id (one group per service, so every service gets every event).
    @KafkaListener(id = "comment-events", idIsGroup = false, topics = "${experio.kafka.comment-events-topic}")
    void onEvent(ConsumerRecord<String, String> record) {
        String type = header(record, "ce_type");
        if (!CommentAddedPayload.TYPE.equals(type)) {
            log.debug("Ignoring event type {} at {}-{}@{}", type, record.topic(), record.partition(), record.offset());
            return;
        }

        UUID eventId = eventId(record);
        CommentAddedPayload payload = jsonMapper.readValue(record.value(), CommentAddedPayload.class).validated();
        handler.handle(eventId, occurredAt(record), payload);
    }

    private static UUID eventId(ConsumerRecord<String, String> record) {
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
    private Instant occurredAt(ConsumerRecord<String, String> record) {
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
