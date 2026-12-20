package com.experio.core.comment;

import java.time.Instant;
import java.util.UUID;

/** Flat projection of one comment plus the viewer's vote, as read by {@link CommentQueryRepository}. */
record CommentRow(
        UUID id,
        UUID postId,
        UUID parentId,
        UUID authorId,
        String authorName,
        String authorAvatarUrl,
        UUID replyToUserId,
        String replyToName,
        String content,
        int upvoteCount,
        int downvoteCount,
        int score,
        int replyCount,
        Instant editedAt,
        Instant deletedAt,
        Instant createdAt,
        Integer myVote
) {
}
