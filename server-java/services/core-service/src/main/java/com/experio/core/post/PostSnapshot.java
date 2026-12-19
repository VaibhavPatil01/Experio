package com.experio.core.post;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * The searchable content of a post, carried inside post events (event-carried state transfer).
 * <p>
 * A consumer (ai-service) builds its own copy from these events instead of calling core-service back
 * for every post: no runtime coupling, and core-service can be down while the AI index still works.
 * <p>
 * Contains only what search and recommendations need. Left out on purpose: the HTML (the plain text
 * is enough), salary, rating, interview date and all engagement counters.
 *
 * @param authorId  null when the author's account was deleted. When {@code anonymous} is true it is
 *                  for internal use only (e.g. "don't recommend users their own post") and must never
 *                  be shown to anyone
 * @param version   the post's optimistic-locking version; increases with every edit
 */
public record PostSnapshot(
        UUID postId,
        UUID authorId,
        boolean anonymous,
        String company,
        String role,
        PostType postType,
        String title,
        String contentText,
        String domain,
        HiringType hiringType,
        InterviewMode interviewMode,
        InterviewResult interviewResult,
        Difficulty difficulty,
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

    public record Round(
            RoundType roundType,
            Difficulty difficulty,
            List<String> topicsCovered,
            List<String> questionsAsked,
            String experienceAndTips
    ) {
    }

    /** Call after flush, so generated values (id, createdAt, version) are present. */
    static PostSnapshot of(Post post) {
        return new PostSnapshot(
                post.getId(),
                post.getAuthor() == null ? null : post.getAuthor().getId(),
                post.isAnonymous(),
                post.getCompany().getName(),
                post.getRole(),
                post.getPostType(),
                post.getTitle(),
                post.getContentText(),
                post.getDomain(),
                post.getHiringType(),
                post.getInterviewMode(),
                post.getInterviewResult(),
                post.getDifficulty(),
                List.copyOf(post.getTechnologies()),
                List.copyOf(post.getDsaTopics()),
                List.copyOf(post.getCoreSubjects()),
                List.copyOf(post.getTags()),
                post.getPreparationDuration(),
                post.getPreparationResources(),
                post.getOverallTips(),
                post.getRounds().stream()
                        .map(round -> new Round(round.getRoundType(), round.getDifficulty(),
                                List.copyOf(round.getTopicsCovered()), List.copyOf(round.getQuestionsAsked()),
                                round.getExperienceAndTips()))
                        .toList(),
                post.getCreatedAt(),
                post.getVersion());
    }
}
