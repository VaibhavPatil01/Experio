package com.experio.core.post.feed;

import com.experio.core.common.security.CurrentUser;
import com.experio.core.post.PostResponse.AuthorView;
import com.experio.core.post.PostResponse.CompanyView;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * A post card in the feed: only what a list item shows. No full content, no rounds,
 * which keeps a 20-item page small and the query free of extra joins.
 */
public record PostSummary(
        UUID id,
        AuthorView author,
        CompanyView company,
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
        int upvoteCount,
        int downvoteCount,
        int score,
        int commentCount,
        long viewCount,
        Integer myVote,
        boolean bookmarked,
        Instant createdAt
) {

    static PostSummary from(PostFeedRow row, CurrentUser viewer) {
        boolean viewerIsAuthor = viewer != null && row.authorId() != null && row.authorId().equals(viewer.id());
        return new PostSummary(
                row.id(),
                AuthorView.of(row.authorId(), row.authorName(), row.authorAvatarUrl(), row.anonymous(), viewerIsAuthor),
                new CompanyView(row.companyId(), row.companyName(), row.companySlug()),
                row.title(),
                row.role(),
                row.postType(),
                row.summary(),
                row.excerpt(),
                row.difficulty(),
                row.interviewResult(),
                row.rating(),
                row.technologies(),
                row.tags(),
                row.upvoteCount(),
                row.downvoteCount(),
                row.score(),
                row.commentCount(),
                row.viewCount(),
                row.myVote(),
                row.bookmarked(),
                row.createdAt());
    }
}
