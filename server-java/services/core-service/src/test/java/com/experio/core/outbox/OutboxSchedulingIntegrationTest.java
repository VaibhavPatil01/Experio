package com.experio.core.outbox;

import com.experio.core.TestcontainersConfiguration;
import com.experio.core.outbox.OutboxIntegrationTest.TestEvent;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The one test with scheduling switched ON: proves the {@code @Scheduled} wiring and the duration
 * properties work, i.e. that an event really leaves the outbox without anyone calling the relay.
 * <p>
 * {@code @DirtiesContext} closes this context afterwards; otherwise the cached context would keep its
 * scheduler running in the background while later test classes run.
 */
@SpringBootTest(properties = {"experio.scheduling.enabled=true", "experio.outbox.poll-interval=100ms"})
@DirtiesContext
@Import(TestcontainersConfiguration.class)
class OutboxSchedulingIntegrationTest {

    @Autowired
    private ApplicationEventPublisher publisher;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @Autowired
    private JdbcTemplate jdbc;

    @MockitoBean
    private JavaMailSender mailSender;

    @Test
    void theScheduledRelay_publishesNewEventsOnItsOwn() throws InterruptedException {
        UUID aggregate = UUID.randomUUID();
        transactionTemplate.executeWithoutResult(status -> publisher.publishEvent(new TestEvent(aggregate, 1)));

        Instant deadline = Instant.now().plus(Duration.ofSeconds(10));
        while (!isPublished(aggregate) && Instant.now().isBefore(deadline)) {
            Thread.sleep(50);
        }
        assertThat(isPublished(aggregate)).isTrue();
    }

    private boolean isPublished(UUID aggregate) {
        return Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT published_at IS NOT NULL FROM outbox_events WHERE aggregate_id = ?", Boolean.class, aggregate));
    }
}
