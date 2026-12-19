package com.experio.core.outbox;

import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.header.Headers;
import org.springframework.kafka.core.KafkaTemplate;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.format.DateTimeFormatter;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;

/**
 * Publishes an outbox message to Kafka and waits for the broker's acknowledgement.
 * <ul>
 *   <li>key = aggregate id: same key, same partition, so one aggregate's events stay in order</li>
 *   <li>value = the JSON payload, untouched</li>
 *   <li>metadata as CloudEvents headers ({@code ce_*}, the CNCF "binary mode" Kafka binding), so any
 *       consumer can read id/type/time without parsing the payload, in any language</li>
 * </ul>
 */
class KafkaOutboxMessageSender implements OutboxMessageSender {

    static final String SOURCE = "/experio/core-service";

    private final KafkaTemplate<String, String> kafkaTemplate;
    private final Duration sendTimeout;

    KafkaOutboxMessageSender(KafkaTemplate<String, String> kafkaTemplate, Duration sendTimeout) {
        this.kafkaTemplate = kafkaTemplate;
        this.sendTimeout = sendTimeout;
    }

    @Override
    public void send(OutboxMessage message) throws Exception {
        ProducerRecord<String, String> record = new ProducerRecord<>(
                EventTopics.forAggregate(message.aggregateType()),
                message.aggregateId().toString(),
                message.payload());

        Headers headers = record.headers();
        header(headers, "ce_specversion", "1.0");
        header(headers, "ce_id", message.eventId().toString());
        header(headers, "ce_source", SOURCE);
        header(headers, "ce_type", message.eventType());
        header(headers, "ce_time", DateTimeFormatter.ISO_INSTANT.format(message.occurredAt()));
        header(headers, "ce_aggregatetype", message.aggregateType()); // CloudEvents extension attribute
        header(headers, "content-type", "application/json");

        try {
            // Blocking on purpose: the relay may mark the row published only after the broker has it
            kafkaTemplate.send(record).get(sendTimeout.toMillis(), TimeUnit.MILLISECONDS);
        } catch (ExecutionException e) {
            // Report the real reason (e.g. TimeoutException, TopicAuthorizationException) in last_error
            throw e.getCause() instanceof Exception cause ? cause : e;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt(); // keep the shutdown signal for the scheduler
            throw e;
        }
    }

    private static void header(Headers headers, String name, String value) {
        headers.add(name, value.getBytes(StandardCharsets.UTF_8));
    }
}
