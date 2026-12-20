package com.experio.notification.config;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.util.List;

/**
 * @param commentEventsTopic topic owned by core-service that this service reads
 * @param aiEventsTopic      topic owned by ai-service that this service reads
 * @param userEventsTopic    topic owned by core-service that this service reads (account deletions)
 * @param deadLetterSuffix   a record that cannot be processed goes to {@code <its topic><suffix>}, a
 *                           topic owned by THIS service; one per source topic keeps replays simple
 * @param replicationFactor  replicas of the dead-letter topics (1 locally, 3 in production)
 */
@Validated
@ConfigurationProperties(prefix = "experio.kafka")
public record KafkaTopicProperties(
        @NotBlank String commentEventsTopic,
        @NotBlank String aiEventsTopic,
        @NotBlank String userEventsTopic,
        @NotBlank String deadLetterSuffix,
        @Min(1) short replicationFactor
) {

    public String deadLetterTopicFor(String sourceTopic) {
        return sourceTopic + deadLetterSuffix;
    }

    public List<String> deadLetterTopics() {
        return List.of(deadLetterTopicFor(commentEventsTopic), deadLetterTopicFor(aiEventsTopic),
                deadLetterTopicFor(userEventsTopic));
    }
}
