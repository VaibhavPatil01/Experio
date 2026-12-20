package com.experio.core.post.feed;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** One row of the feed query: a flat DTO projection, no entities and no lazy loading. */
record PostFeedRow(
        UUID id,
        String title,
        String role,
        String postType,
        String summary,
        String excerpt,
        String difficulty,
        String interviewResult,
        Short rating,
        List<String> technologies,
        List<String> tags,
        boolean anonymous,
        int upvoteCount,
        int downvoteCount,
        int score,
        int commentCount,
        long viewCount,
        Instant createdAt,
        UUID companyId,
        String companyName,
        String companySlug,
        UUID authorId,
        String authorName,
        String authorAvatarUrl,
        Integer myVote,
        boolean bookmarked
) {
}
