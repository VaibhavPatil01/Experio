package com.experio.ai.config;

import com.experio.ai.events.InvalidEventException;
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
 * Same policy as notification-service (retry in place, then dead-letter topic), with slower
 * retries: the usual failure here is Gemini answering "429 Too Many Requests" or Qdrant being briefly
 * unreachable, and hammering a rate-limited API every second only makes it worse.
 * <p>
 * Retries: 2s, 4s, 8s, 16s, 32s (about a minute in total). The partition waits meanwhile, which keeps
 * the order of one entity's events. Malformed events skip the retries: they would fail every time.
 */
@Configuration(proxyBeanMethods = false)
public class KafkaConsumerConfig {

    @Bean
    DefaultErrorHandler kafkaErrorHandler(KafkaTemplate<String, String> kafkaTemplate, KafkaTopicProperties topics) {
        DeadLetterPublishingRecoverer recoverer = new DeadLetterPublishingRecoverer(kafkaTemplate,
                // partition -1: let Kafka choose, so a DLT does not need as many partitions as its source
                (record, exception) -> new TopicPartition(topics.deadLetterTopicFor(record.topic()), -1));

        ExponentialBackOffWithMaxRetries backOff = new ExponentialBackOffWithMaxRetries(5);
        backOff.setInitialInterval(2_000);
        backOff.setMultiplier(2.0);
        backOff.setMaxInterval(60_000);

        DefaultErrorHandler handler = new DefaultErrorHandler(recoverer, backOff);
        handler.addNotRetryableExceptions(InvalidEventException.class, JacksonException.class);
        return handler;
    }

    /** This service owns its dead-letter topics, so it creates them. */
    @Bean
    KafkaAdmin.NewTopics deadLetterTopics(KafkaTopicProperties topics) {
        return new KafkaAdmin.NewTopics(topics.deadLetterTopics().stream()
                .map(name -> TopicBuilder.name(name).partitions(1).replicas(topics.replicationFactor()).build())
                .toArray(NewTopic[]::new));
    }

    /**
     * The topic this service publishes to; the owner (producer) creates it, like core-service does for
     * its topics. 3 partitions, keyed by post id: one post's events stay in order, different posts
     * are consumed in parallel.
     */
    @Bean
    NewTopic aiEventsTopic(KafkaTopicProperties topics) {
        return TopicBuilder.name(topics.aiEventsTopic()).partitions(3).replicas(topics.replicationFactor()).build();
    }
}
