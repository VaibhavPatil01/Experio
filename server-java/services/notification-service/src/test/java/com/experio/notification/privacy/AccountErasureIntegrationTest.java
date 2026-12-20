package com.experio.notification.privacy;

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

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.UUID;

import static com.experio.notification.CommentEvents.COMMENT_ADDED;
import static com.experio.notification.CommentEvents.payload;
import static com.experio.notification.CommentEvents.record;
import static com.experio.notification.TestcontainersConfiguration.USER_EVENTS;
import static org.assertj.core.api.Assertions.assertThat;

/** core-service's "user.deleted.v1" (real Kafka) → the user's notifications erased (real PostgreSQL). */
@IntegrationTest
class AccountErasureIntegrationTest {

    private static final String DLT = "experio.user.events.notification-service.dlt";

    @Autowired
    private KafkaTemplate<String, String> kafkaTemplate;

    @Autowired
    private ConsumerFactory<String, String> consumerFactory;

    @Autowired
    private JdbcClient jdbc;

    private final UUID leaving = UUID.randomUUID();
    private final UUID bob = UUID.randomUUID();
    private final UUID carol = UUID.randomUUID();

    @Test
    void aDeletedAccount_losesItsNotifications_andIsNoLongerNamedInOthers() {
        // leaving commented on bob's post; bob commented on leaving's post and on carol's
        comment(leaving, bob);
        comment(bob, leaving);
        comment(bob, carol);
        Await.until(() -> countFor(bob) == 1 && countFor(leaving) == 1 && countFor(carol) == 1);

        userDeleted(leaving, leaving);
        userDeleted(leaving, leaving); // a redelivery changes nothing
        Await.until(() -> tombstones(leaving) == 1);

        assertThat(countFor(leaving)).isZero();
        // bob keeps the notification, but it no longer says who: it reads "someone commented"
        assertThat(actorsFor(bob)).containsExactly((UUID) null);
        // Nobody else is touched
        assertThat(actorsFor(carol)).containsExactly(bob);
        assertThat(tombstones(bob)).isZero();
    }

    @Test
    void eventsReadAfterTheDeletion_cannotNotifyOrNameTheErasedUser() {
        userDeleted(leaving, leaving);
        Await.until(() -> tombstones(leaving) == 1);

        // Written before the deletion, read after it (comments have their own topic). Same key, so
        // once carol's notification shows up the first event has been processed too.
        UUID key = UUID.randomUUID();
        send(record(key, UUID.randomUUID(), COMMENT_ADDED, Instant.now(), payload(UUID.randomUUID(), bob, leaving, null, null, false)));
        send(record(key, UUID.randomUUID(), COMMENT_ADDED, Instant.now(), payload(UUID.randomUUID(), leaving, carol, null, null, false)));
        Await.until(() -> countFor(carol) == 1);

        assertThat(countFor(leaving)).isZero();
        assertThat(actorsFor(carol)).containsExactly((UUID) null);
    }

    @Test
    void otherUserEventsAreSkipped_andABrokenDeletionGoesToTheDeadLetterTopic() {
        UUID key = UUID.randomUUID();
        send(userEvent(key, "profile.updated.v1", "{\"userId\":\"" + key + "\",\"version\":3}"));
        // Keyed by one user but naming another: it could be applied out of order, so it is refused
        send(userEvent(key, "user.deleted.v1", "{\"userId\":\"" + UUID.randomUUID() + "\"}"));
        userDeleted(key, key);

        Await.until(() -> tombstones(key) == 1); // same key: the two before it were consumed first
        List<ConsumerRecord<String, String>> dead = dltRecordsWithKey(key);
        assertThat(dead).hasSize(1);
        assertThat(dead.getFirst().value()).doesNotContain("version");
    }

    // ---------------------------------------------------------------- helpers

    /** {@code author} commented on a post written by {@code postAuthor}. */
    private void comment(UUID author, UUID postAuthor) {
        send(record(UUID.randomUUID(), UUID.randomUUID(), COMMENT_ADDED, Instant.now(),
                payload(UUID.randomUUID(), author, postAuthor, null, null, false)));
    }

    private void userDeleted(UUID key, UUID userId) {
        send(userEvent(key, "user.deleted.v1", "{\"userId\":\"" + userId + "\"}"));
    }

    private static ProducerRecord<String, String> userEvent(UUID key, String type, String value) {
        ProducerRecord<String, String> record = new ProducerRecord<>(USER_EVENTS, key.toString(), value);
        record.headers()
                .add("ce_specversion", bytes("1.0"))
                .add("ce_id", bytes(UUID.randomUUID().toString()))
                .add("ce_source", bytes("/experio/core-service"))
                .add("ce_type", bytes(type))
                .add("ce_time", bytes(Instant.now().toString()))
                .add("content-type", bytes("application/json"));
        return record;
    }

    private void send(ProducerRecord<String, String> record) {
        kafkaTemplate.send(record).join();
    }

    private long countFor(UUID recipient) {
        return jdbc.sql("SELECT count(*) FROM notifications WHERE recipient_id = :r")
                .param("r", recipient).query(Long.class).single();
    }

    private List<UUID> actorsFor(UUID recipient) {
        return jdbc.sql("SELECT actor_id FROM notifications WHERE recipient_id = :r")
                .param("r", recipient).query((rs, n) -> rs.getObject(1, UUID.class)).list();
    }

    private long tombstones(UUID user) {
        return jdbc.sql("SELECT count(*) FROM deleted_users WHERE user_id = :u")
                .param("u", user).query(Long.class).single();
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
