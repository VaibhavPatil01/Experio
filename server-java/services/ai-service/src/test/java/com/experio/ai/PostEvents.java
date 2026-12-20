package com.experio.ai;

import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.header.internals.RecordHeaders;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.UUID;

import static com.experio.ai.TestcontainersConfiguration.POST_EVENTS;

/**
 * Builds Kafka records exactly as core-service publishes them: key = post id, CloudEvents headers,
 * and the JSON its outbox writes for PostPublishedEvent / PostUpdatedEvent / PostDeletedEvent.
 */
public final class PostEvents {

    public static final String PUBLISHED = "post.published.v1";
    public static final String UPDATED = "post.updated.v1";
    public static final String DELETED = "post.deleted.v1";

    private PostEvents() {
    }

    public static ProducerRecord<String, String> record(String key, String type, String value) {
        ProducerRecord<String, String> record = new ProducerRecord<>(POST_EVENTS, key, value);
        record.headers()
                .add("ce_specversion", bytes("1.0"))
                .add("ce_id", bytes(UUID.randomUUID().toString()))
                .add("ce_type", bytes(type))
                .add("ce_time", bytes(Instant.now().toString()))
                .add("content-type", bytes("application/json"));
        return record;
    }

    /**
     * The same event again (same key, value and headers, so the same ce_id), as at-least-once delivery
     * produces it. A new record object: a sent record's headers are read-only, and the traced
     * KafkaTemplate adds a traceparent header to every record it sends.
     */
    public static ProducerRecord<String, String> redelivery(ProducerRecord<String, String> sent) {
        return new ProducerRecord<>(sent.topic(), sent.partition(), sent.key(), sent.value(),
                new RecordHeaders(sent.headers().toArray()).remove("traceparent"));
    }

    public static ProducerRecord<String, String> changed(String type, UUID postId, UUID authorId, long version, String title) {
        return record(postId.toString(), type, snapshot(postId, authorId, version, title));
    }

    /** A new post (version 0) with its own body text, for search tests. */
    public static ProducerRecord<String, String> published(UUID postId, UUID authorId, String title, String contentText) {
        return record(postId.toString(), PUBLISHED, snapshot(postId, authorId, 0, title, contentText));
    }

    public static ProducerRecord<String, String> deleted(UUID postId) {
        return record(postId.toString(), DELETED, "{\"postId\":\"%s\"}".formatted(postId));
    }

    /** The JSON of a {@code PostPublishedEvent} as written by core-service's outbox. */
    public static String snapshot(UUID postId, UUID authorId, long version, String title) {
        return snapshot(postId, authorId, version, title,
                "Two rounds about Kafka consumer groups and Spring Boot transactions.");
    }

    /** A post written at {@code createdAt}: matching only announces recent posts. */
    public static ProducerRecord<String, String> published(UUID postId, UUID authorId, String title, String contentText,
                                                           Instant createdAt) {
        return record(postId.toString(), PUBLISHED, snapshot(postId, authorId, 0, title, contentText)
                .replace("2026-12-01T08:30:00Z", createdAt.toString()));
    }

    /** An edit of a post written at {@code createdAt} (an edit keeps the original creation time). */
    public static ProducerRecord<String, String> updated(UUID postId, UUID authorId, long version, String title,
                                                         String contentText, Instant createdAt) {
        return record(postId.toString(), UPDATED, snapshot(postId, authorId, version, title, contentText)
                .replace("2026-12-01T08:30:00Z", createdAt.toString()));
    }

    public static String snapshot(UUID postId, UUID authorId, long version, String title, String contentText) {
        return """
                {"post":{
                  "postId":"%s","authorId":"%s","anonymous":true,
                  "company":"Initech","role":"Backend Engineer","postType":"INTERVIEW_EXPERIENCE",
                  "title":"%s",
                  "contentText":"%s",
                  "domain":"Backend","hiringType":"OFF_CAMPUS","interviewMode":"ONLINE",
                  "interviewResult":"SELECTED","difficulty":"MEDIUM",
                  "technologies":["Java","Kafka"],"dsaTopics":["Graphs"],"coreSubjects":["DBMS"],"tags":[],
                  "preparationDuration":"3 months","preparationResources":null,"overallTips":"Know your projects",
                  "rounds":[{"roundType":"TECHNICAL_INTERVIEW","difficulty":"HARD","topicsCovered":["Kafka"],
                             "questionsAsked":["How do consumer groups rebalance?"],"experienceAndTips":"Draw diagrams"}],
                  "createdAt":"2026-12-01T08:30:00Z","version":%d,
                  "someFutureField":"ignored"
                }}
                """.formatted(postId, authorId, title, contentText, version);
    }

    private static byte[] bytes(String value) {
        return value.getBytes(StandardCharsets.UTF_8);
    }
}
