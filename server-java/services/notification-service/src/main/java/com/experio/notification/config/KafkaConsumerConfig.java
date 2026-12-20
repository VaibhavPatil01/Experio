package com.experio.notification.config;

import com.experio.notification.events.InvalidEventException;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.common.TopicPartition;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.KafkaAdmin;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.kafka.support.ExponentialBackOffWithMaxRetries;
import tools.jackson.core.JacksonException;

/**
 * What happens when the listener throws.
 * <ul>
 *   <li><b>Transient</b> failures (database briefly down, ...) are retried in place: 1s, 2s, 4s.
 *       The partition waits meanwhile, so the order of events is kept.</li>
 *   <li><b>Permanent</b> failures (malformed JSON, missing required data) would fail every time, so
 *       they skip the retries.</li>
 *   <li>Either way, a record that still fails is published to the dead-letter topic (with headers
 *       saying why and where it came from) and the consumer moves on. One bad event ("poison pill")
 *       must never block the partition forever; the DLT can be inspected and replayed later.</li>
 * </ul>
 * Spring Boot wires this {@code CommonErrorHandler} bean into the listener container factory.
 */
@Configuration(proxyBeanMethods = false)
public class KafkaConsumerConfig {

    @Bean
    DefaultErrorHandler kafkaErrorHandler(KafkaTemplate<String, String> kafkaTemplate, KafkaTopicProperties topics) {
        DeadLetterPublishingRecoverer recoverer = new DeadLetterPublishingRecoverer(kafkaTemplate,
                // partition -1: let Kafka choose, so the DLT does not need as many partitions as the source
                (record, exception) -> new TopicPartition(topics.deadLetterTopicFor(record.topic()), -1));

        ExponentialBackOffWithMaxRetries backOff = new ExponentialBackOffWithMaxRetries(3);
        backOff.setInitialInterval(1_000);
        backOff.setMultiplier(2.0);
        backOff.setMaxInterval(10_000);

        DefaultErrorHandler handler = new DefaultErrorHandler(recoverer, backOff);
        handler.addNotRetryableExceptions(InvalidEventException.class, JacksonException.class);
        return handler;
    }

    /** This service owns its dead-letter topics (one per source topic), so it creates them. */
    @Bean
    KafkaAdmin.NewTopics deadLetterTopics(KafkaTopicProperties topics) {
        return new KafkaAdmin.NewTopics(topics.deadLetterTopics().stream()
                .map(name -> TopicBuilder.name(name).partitions(1).replicas(topics.replicationFactor()).build())
                .toArray(NewTopic[]::new));
    }
}
