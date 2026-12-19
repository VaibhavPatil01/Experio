package com.experio.ai;

import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.kafka.config.TopicBuilder;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.qdrant.QdrantContainer;
import org.testcontainers.utility.DockerImageName;

/** Real Qdrant and Kafka (same versions as compose.yaml); Gemini is replaced by {@link FakeEmbeddingModel}. */
@TestConfiguration(proxyBeanMethods = false)
public class TestcontainersConfiguration {

    public static final String POST_EVENTS = "experio.post.events";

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
    FakeEmbeddingModel fakeEmbeddingModel() {
        return new FakeEmbeddingModel();
    }

    /** In real environments core-service creates this topic; in tests nobody else is around to do it. */
    @Bean
    NewTopic postEventsTopic() {
        return TopicBuilder.name(POST_EVENTS).partitions(3).replicas(1).build();
    }
}
