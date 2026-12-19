package com.experio.notification.events;

import com.experio.notification.TestcontainersConfiguration;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.header.Header;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.config.KafkaListenerEndpointRegistry;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.KafkaTemplate;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.UUID;
import java.util.function.BooleanSupplier;

import static com.experio.notification.TestcontainersConfiguration.COMMENT_EVENTS;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Real broker, real database: events are produced exactly as core-service produces them (key,
 * CloudEvents headers, JSON payload) and the test waits for their effect in the database.
 * <p>
 * Kafka guarantees order only within a partition, so tests that need "A was consumed before B" send
 * both with the same key and wait for B.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class CommentEventsConsumerIntegrationTest {

    private static final Duration TIMEOUT = Duration.ofSeconds(30);
    private static final String DLT = "experio.comment.events.notification-service.dlt";

    @Autowired
    private KafkaTemplate<String, String> kafkaTemplate;

    @Autowired
    private ConsumerFactory<String, String> consumerFactory;

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private KafkaListenerEndpointRegistry listeners;

    private final UUID postAuthor = UUID.randomUUID();
    private final UUID alice = UUID.randomUUID();
    private final UUID bob = UUID.randomUUID();

    @Test
    void aCommentEvent_becomesANotificationForThePostAuthor() {
        UUID commentId = UUID.randomUUID();
        Instant occurredAt = Instant.parse("2026-12-01T08:30:00Z");

        send(commentId, UUID.randomUUID(), "comment.added.v1", occurredAt,
                payload(commentId, alice, postAuthor, null, null, false));

        awaitTrue(() -> countFor(postAuthor) == 1);
        Map<String, Object> row = jdbc.sql("SELECT * FROM notifications WHERE recipient_id = :r")
                .param("r", postAuthor).query().singleRow();
        assertThat(row.get("type")).isEqualTo("POST_COMMENTED");
        assertThat(row.get("actor_id")).isEqualTo(alice);
        assertThat(row.get("comment_id")).isEqualTo(commentId);
        // Event time, not processing time
        assertThat(((java.sql.Timestamp) row.get("created_at")).toInstant()).isEqualTo(occurredAt);
    }

    @Test
    void aRedeliveredEvent_isProcessedOnlyOnce() {
        UUID key = UUID.randomUUID();
        UUID eventId = UUID.randomUUID();
        String duplicate = payload(UUID.randomUUID(), alice, postAuthor, null, null, false);

        send(key, eventId, "comment.added.v1", Instant.now(), duplicate);
        send(key, eventId, "comment.added.v1", Instant.now(), duplicate); // same ce_id: at-least-once redelivery
        UUID marker = sendMarker(key);

        awaitTrue(() -> countFor(marker) == 1); // same key => the duplicate was consumed before the marker
        assertThat(countFor(postAuthor)).isEqualTo(1);
        assertThat(jdbc.sql("SELECT count(*) FROM processed_events WHERE event_id = :id")
                .param("id", eventId).query(Long.class).single()).isEqualTo(1);
    }

    @Test
    void anAnonymousAuthor_isNotStoredAsTheActor() {
        send(UUID.randomUUID(), UUID.randomUUID(), "comment.added.v1", Instant.now(),
                payload(UUID.randomUUID(), postAuthor, postAuthor, alice, null, true));

        awaitTrue(() -> countFor(alice) == 1);
        assertThat(jdbc.sql("SELECT * FROM notifications WHERE recipient_id = :r")
                .param("r", alice).query().singleRow()).containsEntry("actor_id", null);
    }

    @Test
    void unknownEventTypes_areSkipped_withoutBlockingTheTopic() {
        UUID key = UUID.randomUUID();
        send(key, UUID.randomUUID(), "comment.edited.v1", Instant.now(), "{\"anything\":true}");
        UUID marker = sendMarker(key);

        awaitTrue(() -> countFor(marker) == 1);
        assertThat(dltRecordsWithKey(key, Duration.ofSeconds(2))).isEmpty();
    }

    @Test
    void aPoisonEvent_goesToTheDeadLetterTopic_andLaterEventsStillFlow() {
        UUID key = UUID.randomUUID();
        send(key, UUID.randomUUID(), "comment.added.v1", Instant.now(), "{not json");
        UUID marker = sendMarker(key);

        awaitTrue(() -> countFor(marker) == 1);

        List<ConsumerRecord<String, String>> dead = dltRecordsWithKey(key, TIMEOUT);
        assertThat(dead).hasSize(1);
        assertThat(dead.getFirst().value()).isEqualTo("{not json");
        assertThat(header(dead.getFirst(), "kafka_dlt-original-topic")).isEqualTo(COMMENT_EVENTS);
        assertThat(header(dead.getFirst(), "kafka_dlt-exception-fqcn")).isNotBlank();
    }

    @Test
    void theListener_consumesAsTheServicesOwnGroup() {
        // A listener id silently becomes the group id unless told otherwise; offsets would then be
        // tracked under the wrong group, and renaming the listener would replay the whole topic.
        assertThat(listeners.getListenerContainer("comment-events").getGroupId()).isEqualTo("notification-service");
    }

    // ---------------------------------------------------------------- helpers

    /** A valid event whose only notification goes to a fresh user, to observe "consumed up to here". */
    private UUID sendMarker(UUID key) {
        UUID markerRecipient = UUID.randomUUID();
        send(key, UUID.randomUUID(), "comment.added.v1", Instant.now(),
                payload(UUID.randomUUID(), bob, markerRecipient, null, null, false));
        return markerRecipient;
    }

    private void send(UUID key, UUID eventId, String type, Instant occurredAt, String value) {
        ProducerRecord<String, String> record = new ProducerRecord<>(COMMENT_EVENTS, key.toString(), value);
        record.headers()
                .add("ce_specversion", bytes("1.0"))
                .add("ce_id", bytes(eventId.toString()))
                .add("ce_type", bytes(type))
                .add("ce_time", bytes(occurredAt.toString()))
                .add("content-type", bytes("application/json"));
        kafkaTemplate.send(record).join();
    }

    private static String payload(UUID commentId, UUID author, UUID postAuthor, UUID parentAuthor, UUID replyTo, boolean anonymous) {
        return """
                {"commentId":"%s","postId":"%s","commentAuthorId":"%s","postAuthorId":%s,
                 "parentAuthorId":%s,"replyToUserId":%s,"authorAnonymous":%s,"someFutureField":"ignored"}
                """.formatted(commentId, UUID.randomUUID(), author, json(postAuthor), json(parentAuthor), json(replyTo), anonymous);
    }

    private static String json(UUID value) {
        return value == null ? "null" : "\"" + value + "\"";
    }

    private long countFor(UUID recipient) {
        return jdbc.sql("SELECT count(*) FROM notifications WHERE recipient_id = :r")
                .param("r", recipient).query(Long.class).single();
    }

    private List<ConsumerRecord<String, String>> dltRecordsWithKey(UUID key, Duration wait) {
        Properties overrides = new Properties();
        overrides.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        List<ConsumerRecord<String, String>> found = new java.util.ArrayList<>();
        try (Consumer<String, String> consumer = consumerFactory.createConsumer("dlt-check-" + UUID.randomUUID(), "test", null, overrides)) {
            consumer.subscribe(List.of(DLT));
            Instant deadline = Instant.now().plus(wait);
            while (found.isEmpty() && Instant.now().isBefore(deadline)) {
                consumer.poll(Duration.ofMillis(200)).forEach(record -> {
                    if (key.toString().equals(record.key())) {
                        found.add(record);
                    }
                });
            }
        }
        return found;
    }

    private static void awaitTrue(BooleanSupplier condition) {
        Instant deadline = Instant.now().plus(TIMEOUT);
        while (!condition.getAsBoolean()) {
            assertThat(Instant.now()).as("condition not met within %s", TIMEOUT).isBefore(deadline);
            try {
                Thread.sleep(100);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(e);
            }
        }
    }

    private static String header(ConsumerRecord<String, String> record, String name) {
        Header header = record.headers().lastHeader(name);
        return Optional.ofNullable(header).map(h -> new String(h.value(), StandardCharsets.UTF_8)).orElse(null);
    }

    private static byte[] bytes(String value) {
        return value.getBytes(StandardCharsets.UTF_8);
    }
}
