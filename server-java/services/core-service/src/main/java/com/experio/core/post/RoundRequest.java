package com.experio.core.post;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;

public record RoundRequest(
        @NotNull RoundType roundType,
        @Size(max = 20) String duration,
        Difficulty difficulty,
        @Size(max = 20) List<@NotBlank @Size(max = 100) String> topicsCovered,
        @Size(max = 30) List<@NotBlank @Size(max = 1000) String> questionsAsked,
        @NotBlank @Size(max = 10_000) String experienceAndTips,
        // Wrapper type: the field is optional in JSON. Jackson 3 rejects a missing value for a
        // primitive boolean (FAIL_ON_NULL_FOR_PRIMITIVES is on by default).
        Boolean mostImportant
) {

    RoundDetails toDetails() {
        return new RoundDetails(roundType, duration, difficulty, topicsCovered, questionsAsked,
                experienceAndTips.trim(), Boolean.TRUE.equals(mostImportant));
    }
}
