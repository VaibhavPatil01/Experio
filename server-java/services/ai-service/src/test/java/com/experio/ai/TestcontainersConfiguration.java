package com.experio.ai;

import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.kafka.config.TopicBuilder;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.qdrant.QdrantContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * Real Qdrant, Kafka, PostgreSQL and Redis (same versions as compose.yaml). Gemini is replaced by
 * {@link FakeEmbeddingModel} and {@link FakeChatModel}.
 */
@TestConfiguration(proxyBeanMethods = false)
public class TestcontainersConfiguration {

    public static final String POST_EVENTS = "experio.post.events";
    public static final String USER_EVENTS = "experio.user.events";

    @Bean
    @ServiceConnection
    QdrantContainer qdrantContainer() {
        return new QdrantContainer(DockerImageName.parse("qdrant/qdrant:v1.18.0"));
    }

    @Bean
    @ServiceConnection
    KafkaContainer kafkaContainer() {
        return new KafkaContainer(DockerImageName.parse("apache/kafka-native:4.2.2"));
    }

    @Bean
    @ServiceConnection
    PostgreSQLContainer postgresContainer() {
        return new PostgreSQLContainer(DockerImageName.parse("postgres:17-alpine"));
    }

    /** No dedicated Redis module needed: Spring Boot recognises a GenericContainer by its service name. */
    @Bean
    @ServiceConnection(name = "redis")
    GenericContainer<?> redisContainer() {
        return new GenericContainer<>(DockerImageName.parse("redis:8.2-alpine")).withExposedPorts(6379);
    }

    @Bean
    FakeEmbeddingModel fakeEmbeddingModel() {
        return new FakeEmbeddingModel();
    }

    @Bean
    FakeChatModel fakeChatModel() {
        return new FakeChatModel();
    }

    /** In real environments core-service creates these topics; in tests nobody else is around to do it. */
    @Bean
    NewTopic postEventsTopic() {
        return TopicBuilder.name(POST_EVENTS).partitions(3).replicas(1).build();
    }

    @Bean
    NewTopic userEventsTopic() {
        return TopicBuilder.name(USER_EVENTS).partitions(3).replicas(1).build();
    }
}
