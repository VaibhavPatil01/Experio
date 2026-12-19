package com.experio.core;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * A real Kafka broker for tests that need one. Import it together with
 * {@link TestcontainersConfiguration} and set {@code experio.outbox.transport=kafka}.
 * <p>
 * {@code apache/kafka-native} is the GraalVM build of the same broker: starts in about a second and
 * needs a fraction of the memory, which is ideal for tests (Apache does not recommend it for production).
 * Same version as the broker in compose.yaml.
 */
@TestConfiguration(proxyBeanMethods = false)
public class KafkaTestcontainersConfiguration {

    @Bean
    @ServiceConnection
    KafkaContainer kafkaContainer() {
        return new KafkaContainer(DockerImageName.parse("apache/kafka-native:4.2.2"));
    }
}
