package com.experio.core.post;

import java.util.List;

/** Editable fields of one interview round; its position comes from its index in the list. */
public record RoundDetails(
        RoundType roundType,
        String duration,
        Difficulty difficulty,
        List<String> topicsCovered,
        List<String> questionsAsked,
        String experienceAndTips,
        boolean mostImportant
) {
}
