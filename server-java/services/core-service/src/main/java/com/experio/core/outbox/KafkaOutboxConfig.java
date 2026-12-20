package com.experio.core.outbox;

import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.common.config.TopicConfig;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.KafkaAdmin;
import org.springframework.kafka.core.KafkaTemplate;

/**
 * Active only with {@code experio.outbox.transport=kafka}. Without it no Kafka connection is ever
 * attempted (the auto-configured KafkaAdmin only connects when there are topics to create).
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "experio.outbox.transport", havingValue = "kafka")
class KafkaOutboxConfig {

    @Bean
    OutboxMessageSender kafkaOutboxMessageSender(KafkaTemplate<String, String> kafkaTemplate, OutboxProperties properties) {
        return new KafkaOutboxMessageSender(kafkaTemplate, properties.sendTimeout());
    }

    /**
     * KafkaAdmin creates these at startup if missing (existing topics are left alone, except that it
     * can add partitions). Handy for development; in production topics are usually managed as
     * infrastructure (Terraform, Strimzi KafkaTopic resources) and the app only checks they exist.
     */
    @Bean
    KafkaAdmin.NewTopics experioEventTopics(EventTopicsProperties topics) {
        return new KafkaAdmin.NewTopics(
                topic(EventTopics.COMMENT_EVENTS, topics),
                topic(EventTopics.USER_EVENTS, topics),
                topic(EventTopics.POST_EVENTS, topics));
    }

    private static NewTopic topic(String name, EventTopicsProperties topics) {
        return TopicBuilder.name(name)
                .partitions(topics.partitions())
                .replicas(topics.replicationFactor())
                .config(TopicConfig.RETENTION_MS_CONFIG, String.valueOf(topics.retention().toMillis()))
                .config(TopicConfig.MIN_IN_SYNC_REPLICAS_CONFIG, String.valueOf(topics.minInSyncReplicas()))
                .build();
    }
}
