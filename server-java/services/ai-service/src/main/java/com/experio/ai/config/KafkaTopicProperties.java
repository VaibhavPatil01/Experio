package com.experio.ai.config;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.util.List;

/**
 * @param postEventsTopic   topic owned by core-service that this service reads
 * @param userEventsTopic   topic owned by core-service that this service reads
 * @param aiEventsTopic     topic owned by THIS service: what it publishes (e.g. "post.matched.v1")
 * @param deadLetterSuffix  a record that cannot be processed goes to {@code <its topic><suffix>}, a
 *                          topic owned by THIS service; one per source topic keeps replays simple
 * @param replicationFactor replicas of the topics this service creates (1 locally, 3 in production)
 */
@Validated
@ConfigurationProperties(prefix = "experio.kafka")
public record KafkaTopicProperties(
        @NotBlank String postEventsTopic,
        @NotBlank String userEventsTopic,
        @NotBlank String aiEventsTopic,
        @NotBlank String deadLetterSuffix,
        @Min(1) short replicationFactor
) {

    public String deadLetterTopicFor(String sourceTopic) {
        return sourceTopic + deadLetterSuffix;
    }

    public List<String> deadLetterTopics() {
        return List.of(deadLetterTopicFor(postEventsTopic), deadLetterTopicFor(userEventsTopic));
    }
}
