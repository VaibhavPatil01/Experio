package com.experio.core.outbox;

import com.experio.core.KafkaTestcontainersConfiguration;
import com.experio.core.TestcontainersConfiguration;
import com.experio.core.auth.RegistrationService;
import com.experio.core.user.User;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.header.Header;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.micrometer.metrics.test.autoconfigure.AutoConfigureMetrics;
import org.springframework.boot.micrometer.tracing.test.autoconfigure.AutoConfigureTracing;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Tracing and metrics switched on (tests switch them off by default): a request's trace must survive
 * the outbox, and the outbox must show up in /actuator/prometheus.
 */
@SpringBootTest(properties = "experio.outbox.transport=kafka")
@AutoConfigureMockMvc
@AutoConfigureTracing
@AutoConfigureMetrics
@Import({TestcontainersConfiguration.class, KafkaTestcontainersConfiguration.class})
class OutboxObservabilityIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private RegistrationService registrationService;

    @Autowired
    private OutboxRelay relay;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private ConsumerFactory<String, String> consumerFactory;

    @MockitoBean
    private JavaMailSender mailSender;

    @Test
    void theTraceOfTheRequest_continuesThroughTheOutbox_intoTheKafkaRecord() throws Exception {
        User user = registrationService.register("traced-" + UUID.randomUUID() + "@example.com", "Traced", "password-123");
        // As the gateway would send it: W3C trace context of the caller's span
        String traceId = hex(16);
        String callerSpanId = hex(8);

        updateProfile(user, "00-" + traceId + "-" + callerSpanId + "-01");

        // 1. The row remembers the trace (a span of this service, inside the caller's trace)
        String stored = jdbc.queryForObject("""
                        SELECT trace_parent FROM outbox_events
                        WHERE aggregate_id = ? AND event_type = 'profile.updated.v1'
                        """, String.class, user.getId());
        assertThat(stored).startsWith("00-" + traceId + "-").endsWith("-01").doesNotContain(callerSpanId);

        // 2. Published later, on the relay's thread: the record still carries the same trace
        relay.publishPending();
        ConsumerRecord<String, String> record = consume(user.getId());
        String sent = header(record, "traceparent");
        assertThat(sent).startsWith("00-" + traceId + "-").isNotEqualTo(stored);
    }

    @Test
    void theOutbox_isVisibleInThePrometheusEndpoint() throws Exception {
        User user = registrationService.register("metrics-" + UUID.randomUUID() + "@example.com", "Metrics", "password-123");
        updateProfile(user, null); // writes a profile.updated event
        relay.publishPending();

        String scrape = mockMvc.perform(get("/actuator/prometheus"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        assertThat(scrape)
                .contains("experio_outbox_pending{application=\"core-service\"}")
                .contains("experio_outbox_oldest_pending_age_seconds{application=\"core-service\"}")
                .contains("experio_outbox_parked{application=\"core-service\"}")
                .containsPattern("experio_outbox_events_total\\{application=\"core-service\",outcome=\"published\"} [1-9]")
                // The relay observation's timer, per event type
                .containsPattern("outbox_relay_seconds_count\\{[^}]*event_type=\"[a-z.]+v1\"")
                // Latency buckets for p95/p99
                .contains("http_server_requests_seconds_bucket");
    }

    // ---------------------------------------------------------------- helpers

    /** Replaces the user's new profile (version 0), which publishes profile.updated through the outbox. */
    private void updateProfile(User user, String traceParent) throws Exception {
        MockHttpServletRequestBuilder request = put("/api/v1/users/me/profile")
                .header(HttpHeaders.IF_MATCH, "\"0\"")
                .with(jwt().jwt(token -> token.subject(user.getId().toString()).claim("roles", List.of("USER"))))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"displayName\":\"Observed\",\"skills\":[\"Java\"]}");
        if (traceParent != null) {
            request.header("traceparent", traceParent);
        }
        mockMvc.perform(request).andExpect(status().isOk());
    }

    private ConsumerRecord<String, String> consume(UUID key) {
        Properties overrides = new Properties();
        overrides.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        try (Consumer<String, String> consumer = consumerFactory.createConsumer("trace-" + UUID.randomUUID(), "test", null, overrides)) {
            consumer.subscribe(List.of(EventTopics.USER_EVENTS));
            Instant deadline = Instant.now().plusSeconds(15);
            while (Instant.now().isBefore(deadline)) {
                for (ConsumerRecord<String, String> record : consumer.poll(Duration.ofMillis(200))) {
                    if (key.toString().equals(record.key()) && "profile.updated.v1".equals(header(record, "ce_type"))) {
                        return record;
                    }
                }
            }
        }
        throw new AssertionError("No profile.updated record for " + key);
    }

    private static String header(ConsumerRecord<String, String> record, String name) {
        Header header = record.headers().lastHeader(name);
        return header == null ? null : new String(header.value(), StandardCharsets.UTF_8);
    }

    private static String hex(int bytes) {
        byte[] random = new byte[bytes];
        ThreadLocalRandom.current().nextBytes(random);
        return HexFormat.of().formatHex(random);
    }
}
