package com.experio.notification.config;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * @param commentEventsTopic topic owned by core-service that this service reads
 * @param deadLetterTopic    topic owned by THIS service: records it could not process end up here
 * @param replicationFactor  replicas of the dead-letter topic (1 locally, 3 in production)
 */
@Validated
@ConfigurationProperties(prefix = "experio.kafka")
public record KafkaTopicProperties(
        @NotBlank String commentEventsTopic,
        @NotBlank String deadLetterTopic,
        @Min(1) short replicationFactor
) {
}
