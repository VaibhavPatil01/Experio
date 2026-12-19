package com.experio.notification;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * One annotation for every integration test, so they all get the SAME Spring context.
 * <p>
 * Spring caches a test context by its configuration: if one class adds {@code @AutoConfigureMockMvc}
 * and another uses a real port, that is two contexts, i.e. two PostgreSQL and two Kafka containers.
 * Identical configuration = one context, started once, shared by all classes.
 * <p>
 * A real port (not a mock servlet environment) because the WebSocket tests need a real server.
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, TestJwtConfiguration.class})
public @interface IntegrationTest {
}
