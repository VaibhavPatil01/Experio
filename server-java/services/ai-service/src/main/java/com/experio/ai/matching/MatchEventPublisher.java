package com.experio.ai.matching;

import com.experio.ai.config.KafkaTopicProperties;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.header.Headers;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.format.DateTimeFormatter;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Publishes ai-service's events in the same shape as core-service publishes its own: key = aggregate
 * id, JSON value, CloudEvents headers ({@code ce_*}). Consumers handle both services' events alike.
 * <p>
 * <b>No outbox here, on purpose.</b> core-service needs one because it changes its database AND
 * publishes: without an outbox one can happen without the other. This code changes nothing locally;
 * it only reads Qdrant and publishes. So "consume, compute, publish, then commit the offset" is
 * enough: if publishing fails, the offset is not committed, the post event is processed again and
 * the same event (same id) is published again.
 */
@Component
class MatchEventPublisher {

    static final String SOURCE = "/experio/ai-service";

    private final KafkaTemplate<String, String> kafkaTemplate;
    private final JsonMapper jsonMapper;
    private final KafkaTopicProperties topics;
    private final MatchingProperties properties;
    private final Clock clock;

    MatchEventPublisher(KafkaTemplate<String, String> kafkaTemplate, JsonMapper jsonMapper,
                        KafkaTopicProperties topics, MatchingProperties properties, Clock clock) {
        this.kafkaTemplate = kafkaTemplate;
        this.jsonMapper = jsonMapper;
        this.topics = topics;
        this.properties = properties;
        this.clock = clock;
    }

    void publish(PostMatchedEvent event) {
        ProducerRecord<String, String> record = new ProducerRecord<>(topics.aiEventsTopic(),
                event.postId().toString(), jsonMapper.writeValueAsString(event));
        Headers headers = record.headers();
        header(headers, "ce_specversion", "1.0");
        header(headers, "ce_id", PostMatchedEvent.eventIdFor(event.postId()).toString());
        header(headers, "ce_source", SOURCE);
        header(headers, "ce_type", PostMatchedEvent.TYPE);
        header(headers, "ce_time", DateTimeFormatter.ISO_INSTANT.format(clock.instant()));
        header(headers, "content-type", "application/json");

        try {
            // Wait for the broker: only then may the post event's offset be committed
            kafkaTemplate.send(record).get(properties.sendTimeout().toMillis(), TimeUnit.MILLISECONDS);
        } catch (ExecutionException | TimeoutException e) {
            throw new IllegalStateException("Could not publish " + PostMatchedEvent.TYPE + " for post " + event.postId(), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while publishing " + PostMatchedEvent.TYPE, e);
        }
    }

    private static void header(Headers headers, String name, String value) {
        headers.add(name, value.getBytes(StandardCharsets.UTF_8));
    }
}
