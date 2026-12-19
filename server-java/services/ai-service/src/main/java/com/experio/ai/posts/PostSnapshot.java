package com.experio.ai.posts;

import com.experio.ai.events.InvalidEventException;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * This service's own copy of the post contract published by core-service ("post.published.v1",
 * "post.updated.v1"). Deliberately NOT a shared jar with core-service: each service owns its model and
 * reads only the fields it needs (tolerant reader), so core-service can add fields without a
 * coordinated release.
 * <p>
 * Enum-like fields are plain strings for the same reason: a new value on the producer side (a new
 * round type, say) must not make this consumer fail to parse the event.
 */
public record PostSnapshot(
        UUID postId,
        UUID authorId,
        boolean anonymous,
        String company,
        String role,
        String postType,
        String title,
        String contentText,
        String domain,
        String hiringType,
        String interviewMode,
        String interviewResult,
        String difficulty,
        List<String> technologies,
        List<String> dsaTopics,
        List<String> coreSubjects,
        List<String> tags,
        String preparationDuration,
        String preparationResources,
        String overallTips,
        List<Round> rounds,
        Instant createdAt,
        long version
) {

    public PostSnapshot {
        technologies = listOrEmpty(technologies);
        dsaTopics = listOrEmpty(dsaTopics);
        coreSubjects = listOrEmpty(coreSubjects);
        tags = listOrEmpty(tags);
        rounds = listOrEmpty(rounds);
    }

    public record Round(
            String roundType,
            String difficulty,
            List<String> topicsCovered,
            List<String> questionsAsked,
            String experienceAndTips
    ) {
        public Round {
            topicsCovered = listOrEmpty(topicsCovered);
            questionsAsked = listOrEmpty(questionsAsked);
        }
    }

    /** Checks what indexing cannot do without; everything else is optional. */
    public PostSnapshot validated() {
        if (postId == null) {
            throw new InvalidEventException("Post snapshot without postId");
        }
        if (company == null || company.isBlank() || title == null || title.isBlank()) {
            throw new InvalidEventException("Post " + postId + " has no company or title");
        }
        if (createdAt == null || version < 0) {
            throw new InvalidEventException("Post " + postId + " has no createdAt or a negative version");
        }
        return this;
    }

    private static <T> List<T> listOrEmpty(List<T> list) {
        return list == null ? List.of() : list.stream().filter(Objects::nonNull).toList();
    }
}
