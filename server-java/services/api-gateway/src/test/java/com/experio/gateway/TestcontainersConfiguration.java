package com.experio.gateway;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.utility.DockerImageName;

/** A real Redis, so the rate limiter's Lua script runs exactly as in production. */
@TestConfiguration(proxyBeanMethods = false)
public class TestcontainersConfiguration {

    // No dedicated Redis module needed: Spring Boot recognises a GenericContainer by its service name
    @Bean
    @ServiceConnection(name = "redis")
    GenericContainer<?> redisContainer() {
        return new GenericContainer<>(DockerImageName.parse("redis:8.2-alpine")).withExposedPorts(6379);
    }
}
