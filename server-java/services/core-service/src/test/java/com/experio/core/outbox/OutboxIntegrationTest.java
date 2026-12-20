package com.experio.core.outbox;

import com.experio.core.TestcontainersConfiguration;
import com.experio.core.auth.RegistrationService;
import com.experio.core.common.events.IntegrationEvent;
import com.experio.core.profile.ProfileRequest;
import com.experio.core.profile.ProfileService;
import com.experio.core.user.User;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.Predicate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@Import({TestcontainersConfiguration.class, OutboxIntegrationTest.RecordingSenderConfig.class})
class OutboxIntegrationTest {

    @Autowired
    private OutboxRelay relay;

    @Autowired
    private RecordingSender sender;

    @Autowired
    private ApplicationEventPublisher publisher;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private RegistrationService registrationService;

    @Autowired
    private ProfileService profileService;

    @MockitoBean
    private JavaMailSender mailSender;

    @BeforeEach
    void setUp() {
        // Other test classes leave unpublished rows behind (scheduling is off in tests)
        jdbc.update("DELETE FROM outbox_events");
        sender.reset();
    }

    // ---------------------------------------------------------------- writing (atomicity)

    @Test
    void aBusinessChange_andItsOutboxRow_areCommittedTogether() {
        User user = registrationService.register("outbox-" + UUID.randomUUID() + "@example.com", "Outbox", "S3cret!pass");

        profileService.replaceMine(user.getId(), 0, profileNamed("Renamed"));

        Map<String, Object> row = jdbc.queryForMap(
                "SELECT event_type, aggregate_type, aggregate_id, payload ->> 'version' AS version, published_at "
                        + "FROM outbox_events WHERE aggregate_id = ?", user.getId());
        assertThat(row.get("event_type")).isEqualTo("profile.updated.v1");
        assertThat(row.get("aggregate_type")).isEqualTo("user");
        assertThat(row.get("version")).isEqualTo("1");
        assertThat(row.get("published_at")).isNull();
    }

    @Test
    void aRolledBackTransaction_leavesNoOutboxRow() {
        UUID aggregate = UUID.randomUUID();

        transactionTemplate.executeWithoutResult(status -> {
            publisher.publishEvent(new TestEvent(aggregate, 1));
            status.setRollbackOnly(); // e.g. a later step of the use case failed
        });

        assertThat(pendingCount()).isZero();
    }

    @Test
    void publishingOutsideATransaction_isRejected() {
        assertThatThrownBy(() -> publisher.publishEvent(new TestEvent(UUID.randomUUID(), 1)))
                .isInstanceOf(IllegalTransactionStateException.class);
        assertThat(pendingCount()).isZero();
    }

    // ---------------------------------------------------------------- relaying

    @Test
    void relay_sendsPendingEventsInOrder_andNeverSendsThemAgain() {
        UUID aggregate = UUID.randomUUID();
        append(new TestEvent(aggregate, 1), new TestEvent(aggregate, 2), new TestEvent(UUID.randomUUID(), 3));

        // Run 1 claims events 1 and 3; event 2 waits because event 1 of its aggregate is still pending
        assertThat(relay.publishPending()).isEqualTo(2);
        assertThat(relay.publishPending()).isEqualTo(1);
        assertThat(relay.publishPending()).isZero();

        assertThat(sender.sent).extracting(OutboxIntegrationTest::seq).containsExactly(1, 3, 2);
        assertThat(sender.sent.peek().eventType()).isEqualTo("test.happened.v1");
        assertThat(pendingCount()).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM outbox_events WHERE published_at IS NOT NULL", Integer.class))
                .isEqualTo(3);
    }

    @Test
    void aFailedSend_isRetriedWithBackoff_andHoldsBackLaterEventsOfTheSameAggregateOnly() {
        UUID failing = UUID.randomUUID();
        UUID other = UUID.randomUUID();
        append(new TestEvent(failing, 1), new TestEvent(failing, 2), new TestEvent(other, 3));
        sender.failWhen = message -> message.aggregateId().equals(failing);

        // Run 1: event 1 fails, so the batch stops (the broker might be down) and nothing is sent
        assertThat(relay.publishPending()).isZero();
        Map<String, Object> failed = row(1);
        assertThat(failed.get("attempts")).isEqualTo(1);
        assertThat((String) failed.get("last_error")).contains("broker unavailable");
        assertThat(((Timestamp) failed.get("next_attempt_at")).toInstant()).isAfter(Instant.now());

        // Run 2: event 1 is backing off, event 2 must wait for it, event 3 belongs to another aggregate
        assertThat(relay.publishPending()).isEqualTo(1);
        assertThat(sender.sent).extracting(OutboxIntegrationTest::seq).containsExactly(3);

        // The broker recovers and the backoff is over: 1 and then 2 go out, in order
        sender.failWhen = message -> false;
        jdbc.update("UPDATE outbox_events SET next_attempt_at = now() - interval '1 second' WHERE payload ->> 'seq' = '1'");
        drain();
        assertThat(sender.sent).extracting(OutboxIntegrationTest::seq).containsExactly(3, 1, 2);
    }

    @Test
    void anEventThatKeepsFailing_isParked_andNoLongerBlocksItsAggregate() {
        UUID aggregate = UUID.randomUUID();
        append(new TestEvent(aggregate, 1), new TestEvent(aggregate, 2));
        jdbc.update("UPDATE outbox_events SET attempts = 19 WHERE payload ->> 'seq' = '1'"); // max-attempts is 20
        sender.failWhen = message -> seq(message) == 1;

        relay.publishPending();
        Map<String, Object> parked = row(1);
        assertThat(parked.get("attempts")).isEqualTo(20);
        assertThat(parked.get("dead_at")).isNotNull();
        assertThat(parked.get("published_at")).isNull();

        drain();
        assertThat(sender.sent).extracting(OutboxIntegrationTest::seq).containsExactly(2);
    }

    @Test
    void concurrentRelays_shareTheWork_withoutSendingAnyEventTwice() throws Exception {
        for (int i = 0; i < 40; i++) {
            append(new TestEvent(UUID.randomUUID(), i));
        }
        sender.delay = Duration.ofMillis(10); // keep the row locks held long enough to overlap

        CountDownLatch start = new CountDownLatch(1);
        try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
            List<Future<?>> runs = List.of(
                    pool.submit(() -> drainAfter(start)),
                    pool.submit(() -> drainAfter(start)));
            start.countDown();
            for (Future<?> run : runs) {
                run.get();
            }
        }

        assertThat(sender.sent).hasSize(40);
        assertThat(sender.sent.stream().map(OutboxMessage::eventId).distinct()).hasSize(40);
        assertThat(pendingCount()).isZero();
    }

    @Test
    void cleanup_deletesOnlyPublishedEventsOlderThanTheRetention() {
        insertRow("now() - interval '8 days'");  // expired
        insertRow("now() - interval '1 day'");   // still within the 7 days
        insertRow(null);                         // pending, never deleted however old

        assertThat(relay.deleteExpired()).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM outbox_events", Integer.class)).isEqualTo(2);
    }

    // ---------------------------------------------------------------- helpers

    record TestEvent(UUID aggregateId, int seq) implements IntegrationEvent {

        @Override
        public String eventType() {
            return "test.happened.v1";
        }

        @Override
        public String aggregateType() {
            return "test";
        }
    }

    private void append(IntegrationEvent... events) {
        // One transaction per event, like separate requests
        for (IntegrationEvent event : events) {
            transactionTemplate.executeWithoutResult(status -> publisher.publishEvent(event));
        }
    }

    private void drain() {
        while (relay.publishPending() > 0) {
            // keep going until nothing is due
        }
    }

    private Void drainAfter(CountDownLatch start) throws InterruptedException {
        start.await();
        while (relay.publishPending(5) > 0) {
            // small batches, so both relays keep competing for rows
        }
        return null;
    }

    private Map<String, Object> row(int seq) {
        return jdbc.queryForMap("SELECT * FROM outbox_events WHERE payload ->> 'seq' = ?", String.valueOf(seq));
    }

    private int pendingCount() {
        return jdbc.queryForObject(
                "SELECT count(*) FROM outbox_events WHERE published_at IS NULL AND dead_at IS NULL", Integer.class);
    }

    private void insertRow(String publishedAtSql) {
        jdbc.update("""
                INSERT INTO outbox_events (event_id, event_type, aggregate_type, aggregate_id, payload, occurred_at, published_at)
                VALUES (?, 'test.happened.v1', 'test', ?, '{}', now() - interval '30 days', %s)
                """.formatted(publishedAtSql == null ? "NULL" : publishedAtSql), UUID.randomUUID(), UUID.randomUUID());
    }

    private static int seq(OutboxMessage message) {
        return JsonPath.read(message.payload(), "$.seq");
    }

    private static ProfileRequest profileNamed(String displayName) {
        return new ProfileRequest(displayName, null, null, null, null, null, null,
                null, null, null, null, null, null, null, null, null, null, null, null);
    }

    /** Stands in for the broker: records what was sent, and can be told to fail or to be slow. */
    static class RecordingSender implements OutboxMessageSender {

        final Queue<OutboxMessage> sent = new ConcurrentLinkedQueue<>();
        volatile Predicate<OutboxMessage> failWhen = message -> false;
        volatile Duration delay = Duration.ZERO;

        @Override
        public void send(OutboxMessage message) throws Exception {
            if (!delay.isZero()) {
                Thread.sleep(delay);
            }
            if (failWhen.test(message)) {
                throw new IllegalStateException("broker unavailable");
            }
            sent.add(message);
        }

        void reset() {
            sent.clear();
            failWhen = message -> false;
            delay = Duration.ZERO;
        }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class RecordingSenderConfig {

        @Bean
        @Primary
        RecordingSender recordingSender() {
            return new RecordingSender();
        }
    }
}
