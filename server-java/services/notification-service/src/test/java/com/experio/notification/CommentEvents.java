package com.experio.notification;

import org.apache.kafka.clients.producer.ProducerRecord;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.UUID;

import static com.experio.notification.TestcontainersConfiguration.COMMENT_EVENTS;

/** Builds Kafka records exactly as core-service publishes them: key, CloudEvents headers, JSON payload. */
public final class CommentEvents {

    public static final String COMMENT_ADDED = "comment.added.v1";

    private CommentEvents() {
    }

    public static ProducerRecord<String, String> record(UUID key, UUID eventId, String type, Instant occurredAt, String value) {
        ProducerRecord<String, String> record = new ProducerRecord<>(COMMENT_EVENTS, key.toString(), value);
        record.headers()
                .add("ce_specversion", bytes("1.0"))
                .add("ce_id", bytes(eventId.toString()))
                .add("ce_type", bytes(type))
                .add("ce_time", bytes(occurredAt.toString()))
                .add("content-type", bytes("application/json"));
        return record;
    }

    /** A {@code comment.added.v1} event, with a fresh key and event id. */
    public static ProducerRecord<String, String> commentAdded(String payload) {
        return record(UUID.randomUUID(), UUID.randomUUID(), COMMENT_ADDED, Instant.now(), payload);
    }

    public static String payload(UUID commentId, UUID author, UUID postAuthor, UUID parentAuthor, UUID replyTo, boolean anonymous) {
        return """
                {"commentId":"%s","postId":"%s","commentAuthorId":"%s","postAuthorId":%s,
                 "parentAuthorId":%s,"replyToUserId":%s,"authorAnonymous":%s,"someFutureField":"ignored"}
                """.formatted(commentId, UUID.randomUUID(), author, json(postAuthor), json(parentAuthor), json(replyTo), anonymous);
    }

    private static String json(UUID value) {
        return value == null ? "null" : "\"" + value + "\"";
    }

    private static byte[] bytes(String value) {
        return value.getBytes(StandardCharsets.UTF_8);
    }
}
