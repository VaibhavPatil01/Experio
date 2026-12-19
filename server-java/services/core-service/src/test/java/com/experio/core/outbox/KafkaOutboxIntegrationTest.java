package com.experio.core.outbox;

import com.experio.core.KafkaTestcontainersConfiguration;
import com.experio.core.TestcontainersConfiguration;
import com.experio.core.common.events.IntegrationEvent;
import com.experio.core.outbox.OutboxIntegrationTest.TestEvent;
import com.experio.core.profile.ProfileSnapshot;
import com.experio.core.profile.ProfileUpdatedEvent;
import com.jayway.jsonpath.JsonPath;
import org.apache.kafka.clients.admin.AdminClient;
import org.apache.kafka.clients.admin.Config;
import org.apache.kafka.clients.admin.TopicDescription;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.config.ConfigResource;
import org.apache.kafka.common.config.TopicConfig;
import org.apache.kafka.common.header.Header;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.KafkaAdmin;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;
import java.util.function.Predicate;

import static org.assertj.core.api.Assertions.assertThat;

/** The outbox end to end against a real broker: database row -> relay -> Kafka topic. */
@SpringBootTest(properties = "experio.outbox.transport=kafka")
@Import({TestcontainersConfiguration.class, KafkaTestcontainersConfiguration.class})
class KafkaOutboxIntegrationTest {

    @Autowired
    private OutboxRelay relay;

    @Autowired
    private ApplicationEventPublisher publisher;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private ConsumerFactory<String, String> consumerFactory;

    @Autowired
    private KafkaAdmin kafkaAdmin;

    @MockitoBean
    private JavaMailSender mailSender;

    @BeforeEach
    void setUp() {
        jdbc.update("DELETE FROM outbox_events");
    }

    @Test
    void topics_areCreatedAtStartup_withTheConfiguredShape() throws Exception {
        Map<String, TopicDescription> topics = kafkaAdmin.describeTopics(EventTopics.COMMENT_EVENTS, EventTopics.USER_EVENTS);
        assertThat(topics.values()).allSatisfy(topic -> assertThat(topic.partitions()).hasSize(3));

        try (AdminClient admin = AdminClient.create(kafkaAdmin.getConfigurationProperties())) {
            ConfigResource resource = new ConfigResource(ConfigResource.Type.TOPIC, EventTopics.USER_EVENTS);
            Config config = admin.describeConfigs(List.of(resource)).all().get().get(resource);
            assertThat(config.get(TopicConfig.RETENTION_MS_CONFIG).value()).isEqualTo(String.valueOf(Duration.ofDays(7).toMillis()));
        }
    }

    @Test
    void anEvent_arrivesOnItsAggregatesTopic_keyedByAggregateId_withCloudEventsHeaders() {
        UUID userId = UUID.randomUUID();
        append(profileUpdated(userId, 3));
        UUID eventId = jdbc.queryForObject("SELECT event_id FROM outbox_events WHERE aggregate_id = ?", UUID.class, userId);

        assertThat(relay.publishPending()).isEqualTo(1);

        ConsumerRecord<String, String> record = consume(EventTopics.USER_EVENTS, keyed(userId), 1).getFirst();
        assertThat(record.key()).isEqualTo(userId.toString());
        assertThat((Integer) JsonPath.read(record.value(), "$.version")).isEqualTo(3);
        assertThat(header(record, "ce_specversion")).isEqualTo("1.0");
        assertThat(header(record, "ce_id")).isEqualTo(eventId.toString());
        assertThat(header(record, "ce_type")).isEqualTo("profile.updated.v1");
        assertThat(header(record, "ce_source")).isEqualTo("/experio/core-service");
        assertThat(header(record, "ce_aggregatetype")).isEqualTo("user");
        assertThat(Instant.parse(header(record, "ce_time"))).isBeforeOrEqualTo(Instant.now());
        assertThat(header(record, "content-type")).isEqualTo("application/json");

        assertThat(jdbc.queryForObject("SELECT published_at IS NOT NULL FROM outbox_events WHERE event_id = ?", Boolean.class, eventId))
                .isTrue();
    }

    @Test
    void eventsOfOneAggregate_landInOnePartition_inTheOrderTheyHappened() {
        UUID userId = UUID.randomUUID();
        for (int version = 1; version <= 5; version++) {
            append(profileUpdated(userId, version));
            append(profileUpdated(UUID.randomUUID(), version)); // other users in between
        }
        while (relay.publishPending() > 0) {
            // drain
        }

        List<ConsumerRecord<String, String>> records = consume(EventTopics.USER_EVENTS, keyed(userId), 5);
        assertThat(records).extracting(ConsumerRecord::partition).containsOnly(records.getFirst().partition());
        assertThat(records).extracting(r -> (Integer) JsonPath.read(r.value(), "$.version")).containsExactly(1, 2, 3, 4, 5);
    }

    @Test
    void anEventWithoutATopic_isNotLost_butRecordedAsAFailedAttempt() {
        append(new TestEvent(UUID.randomUUID(), 1)); // aggregate type "test" has no topic

        assertThat(relay.publishPending()).isZero();

        Map<String, Object> row = jdbc.queryForMap("SELECT attempts, last_error, published_at FROM outbox_events");
        assertThat(row.get("attempts")).isEqualTo(1);
        assertThat((String) row.get("last_error")).contains("No Kafka topic for aggregate type 'test'");
        assertThat(row.get("published_at")).isNull();
    }

    // ---------------------------------------------------------------- helpers

    private void append(IntegrationEvent event) {
        transactionTemplate.executeWithoutResult(status -> publisher.publishEvent(event));
    }

    /** Any event works for testing the transport; the profile content is irrelevant here. */
    private static ProfileUpdatedEvent profileUpdated(UUID userId, long version) {
        return new ProfileUpdatedEvent(userId, version,
                new ProfileSnapshot(null, null, 0, List.of(), List.of(), List.of(), List.of(), List.of(), List.of()));
    }

    /**
     * Reads the topic from the beginning with a fresh consumer group until {@code expected} matching
     * records arrived (or 15 s passed). Other tests' records on the same topic are filtered out.
     */
    private List<ConsumerRecord<String, String>> consume(String topic, Predicate<ConsumerRecord<String, String>> filter, int expected) {
        Properties overrides = new Properties();
        overrides.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        List<ConsumerRecord<String, String>> matching = new ArrayList<>();
        try (Consumer<String, String> consumer = consumerFactory.createConsumer("test-" + UUID.randomUUID(), "test", null, overrides)) {
            consumer.subscribe(List.of(topic));
            Instant deadline = Instant.now().plusSeconds(15);
            while (matching.size() < expected && Instant.now().isBefore(deadline)) {
                consumer.poll(Duration.ofMillis(200)).forEach(record -> {
                    if (filter.test(record)) {
                        matching.add(record);
                    }
                });
            }
        }
        assertThat(matching).as("records received from %s", topic).hasSize(expected);
        return matching;
    }

    private static Predicate<ConsumerRecord<String, String>> keyed(UUID key) {
        return record -> key.toString().equals(record.key());
    }

    private static String header(ConsumerRecord<String, String> record, String name) {
        Header header = record.headers().lastHeader(name);
        return header == null ? null : new String(header.value(), StandardCharsets.UTF_8);
    }
}
