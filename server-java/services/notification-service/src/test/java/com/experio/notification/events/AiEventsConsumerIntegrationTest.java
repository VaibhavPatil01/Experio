package com.experio.notification.events;

import com.experio.notification.Await;
import com.experio.notification.IntegrationTest;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.web.servlet.MockMvc;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;

import static com.experio.notification.TestcontainersConfiguration.AI_EVENTS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** ai-service's "post.matched.v1" events, produced exactly as ai-service produces them, end to end. */
@IntegrationTest
class AiEventsConsumerIntegrationTest {

    private static final String DLT = "experio.ai.events.notification-service.dlt";

    @Autowired
    private KafkaTemplate<String, String> kafkaTemplate;

    @Autowired
    private ConsumerFactory<String, String> consumerFactory;

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private MockMvc mockMvc;

    private final UUID alice = UUID.randomUUID();
    private final UUID bob = UUID.randomUUID();

    @Test
    void aPostMatch_becomesANotificationForEveryMatchedUser() throws Exception {
        UUID post = UUID.randomUUID();
        Instant occurredAt = Instant.parse("2026-12-20T09:15:00Z");

        send(post, UUID.randomUUID(), "post.matched.v1", occurredAt, matched(post, alice, 82, bob, 55));

        Await.until(() -> countFor(alice) == 1 && countFor(bob) == 1);
        Map<String, Object> row = jdbc.sql("SELECT * FROM notifications WHERE recipient_id = :r")
                .param("r", alice).query().singleRow();
        assertThat(row).containsEntry("type", "POST_MATCHED").containsEntry("post_id", post)
                .containsEntry("actor_id", null).containsEntry("comment_id", null);
        assertThat(((Number) row.get("match_percent")).intValue()).isEqualTo(82);

        // The API (and the WebSocket push, same DTO) carries the percentage for the badge
        mockMvc.perform(get("/api/v1/notifications").with(jwt().jwt(t -> t.subject(alice.toString()).claim("roles", List.of("USER")))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].type").value("POST_MATCHED"))
                .andExpect(jsonPath("$.items[0].postId").value(post.toString()))
                .andExpect(jsonPath("$.items[0].matchPercent").value(82))
                .andExpect(jsonPath("$.items[0].actorId").value(nullValue()))
                .andExpect(jsonPath("$.items[0].createdAt").value(occurredAt.toString()));
    }

    @Test
    void theSamePostAnnouncedTwice_notifiesOnce() {
        UUID post = UUID.randomUUID();
        UUID eventId = UUID.randomUUID(); // ai-service derives it from the post id: a repeat has the same id

        send(post, eventId, "post.matched.v1", Instant.now(), matched(post, alice, 70, bob, 60));
        send(post, eventId, "post.matched.v1", Instant.now(), matched(post, alice, 70, bob, 60));
        UUID marker = UUID.randomUUID();
        send(post, UUID.randomUUID(), "post.matched.v1", Instant.now(), matched(UUID.randomUUID(), marker, 50, marker, 50));

        Await.until(() -> countFor(marker) == 1); // same key: both duplicates were consumed before it
        assertThat(countFor(alice)).isEqualTo(1);
        assertThat(countFor(bob)).isEqualTo(1);
    }

    @Test
    void unknownTypesAreSkipped_andBrokenEventsGoToTheirOwnDeadLetterTopic() {
        UUID key = UUID.randomUUID();
        send(key, UUID.randomUUID(), "resume.analyzed.v1", Instant.now(), "{\"anything\":true}");
        send(key, UUID.randomUUID(), "post.matched.v1", Instant.now(), "{\"postId\":\"" + key + "\"}");
        UUID marker = UUID.randomUUID();
        send(key, UUID.randomUUID(), "post.matched.v1", Instant.now(), matched(UUID.randomUUID(), marker, 50, marker, 50));

        Await.until(() -> countFor(marker) == 1);
        List<ConsumerRecord<String, String>> dead = dltRecordsWithKey(key);
        assertThat(dead).hasSize(1);
        assertThat(dead.getFirst().value()).doesNotContain("anything");
    }

    // ---------------------------------------------------------------- helpers

    private static String matched(UUID post, UUID first, int firstPercent, UUID second, int secondPercent) {
        return """
                {"postId":"%s","matches":[{"userId":"%s","matchPercent":%d},{"userId":"%s","matchPercent":%d}],
                 "someFutureField":1}
                """.formatted(post, first, firstPercent, second, secondPercent);
    }

    private void send(UUID key, UUID eventId, String type, Instant occurredAt, String value) {
        ProducerRecord<String, String> record = new ProducerRecord<>(AI_EVENTS, key.toString(), value);
        record.headers()
                .add("ce_specversion", bytes("1.0"))
                .add("ce_id", bytes(eventId.toString()))
                .add("ce_source", bytes("/experio/ai-service"))
                .add("ce_type", bytes(type))
                .add("ce_time", bytes(occurredAt.toString()))
                .add("content-type", bytes("application/json"));
        kafkaTemplate.send(record).join();
    }

    private long countFor(UUID recipient) {
        return jdbc.sql("SELECT count(*) FROM notifications WHERE recipient_id = :r")
                .param("r", recipient).query(Long.class).single();
    }

    private List<ConsumerRecord<String, String>> dltRecordsWithKey(UUID key) {
        Properties overrides = new Properties();
        overrides.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        List<ConsumerRecord<String, String>> found = new ArrayList<>();
        try (Consumer<String, String> consumer = consumerFactory.createConsumer("dlt-check-" + UUID.randomUUID(), "test", null, overrides)) {
            consumer.subscribe(List.of(DLT));
            Instant deadline = Instant.now().plus(Await.TIMEOUT);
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

    private static byte[] bytes(String value) {
        return value.getBytes(StandardCharsets.UTF_8);
    }
}
