package com.experio.notification;

import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.kafka.config.TopicBuilder;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

/** Real PostgreSQL and Kafka for integration tests (same versions as compose.yaml). */
@TestConfiguration(proxyBeanMethods = false)
public class TestcontainersConfiguration {

    public static final String COMMENT_EVENTS = "experio.comment.events";
    public static final String AI_EVENTS = "experio.ai.events";
    public static final String USER_EVENTS = "experio.user.events";

    @Bean
    @ServiceConnection
    PostgreSQLContainer postgresContainer() {
        return new PostgreSQLContainer(DockerImageName.parse("postgres:17-alpine"));
    }

    @Bean
    @ServiceConnection
    KafkaContainer kafkaContainer() {
        return new KafkaContainer(DockerImageName.parse("apache/kafka-native:4.2.2"));
    }

    /** In real environments core-service creates this topic; in tests nobody else is around to do it. */
    @Bean
    NewTopic commentEventsTopic() {
        return TopicBuilder.name(COMMENT_EVENTS).partitions(3).replicas(1).build();
    }

    /** Created by ai-service in real environments. */
    @Bean
    NewTopic aiEventsTopic() {
        return TopicBuilder.name(AI_EVENTS).partitions(3).replicas(1).build();
    }

    /** Created by core-service in real environments. */
    @Bean
    NewTopic userEventsTopic() {
        return TopicBuilder.name(USER_EVENTS).partitions(3).replicas(1).build();
    }
}
