package com.experio.ai.matching;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;

/** Post-to-profile matching (see application.yaml for what each value means). */
@Validated
@ConfigurationProperties(prefix = "experio.ai.matching")
public record MatchingProperties(
        boolean enabled,
        @DecimalMin("0.0") @DecimalMax("1.0") float minSimilarity,
        @Min(1) @Max(1000) int maxRecipients,
        @NotNull Duration maxPostAge,
        @NotNull Duration sendTimeout
) {
}
