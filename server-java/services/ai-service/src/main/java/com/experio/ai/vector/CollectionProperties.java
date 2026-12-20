package com.experio.ai.vector;

import jakarta.validation.constraints.NotBlank;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Qdrant collections owned by this service. New names, not the Node app's "interviews"/"users", so
 * both apps can run against the same Qdrant cluster during the migration without touching each other.
 */
@Validated
@ConfigurationProperties(prefix = "experio.ai.collections")
public record CollectionProperties(@NotBlank String posts, @NotBlank String users) {
}
