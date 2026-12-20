package com.experio.core.comment;

import com.experio.core.common.security.CurrentUser;
import com.experio.core.post.PostResponse.AuthorView;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * A comment as returned by the API.
 *
 * @param author   null for a deleted comment
 * @param replyTo  the user a reply-to-reply answers ("@name"), or null
 * @param content  null for a deleted comment (shown as "[deleted]" by the client)
 * @param replies  preview of the first replies (top-level comments only)
 */
public record CommentView(
        UUID id,
        UUID postId,
        UUID parentId,
        AuthorView author,
        AuthorView replyTo,
        String content,
        boolean deleted,
        boolean edited,
        int upvoteCount,
        int downvoteCount,
        int score,
        int replyCount,
        Integer myVote,
        boolean canEdit,
        boolean canDelete,
        Instant createdAt,
        List<CommentView> replies
) {

    static CommentView from(CommentRow row, PostContext post, CurrentUser viewer, List<CommentView> replies) {
        boolean deleted = row.deletedAt() != null;
        boolean viewerIsAuthor = viewer != null && row.authorId() != null && row.authorId().equals(viewer.id());
        boolean viewerModerates = viewer != null && (viewer.admin() || viewer.id().equals(post.postAuthorId()));

        AuthorView author = deleted ? null
                : AuthorView.of(row.authorId(), row.authorName(), row.authorAvatarUrl(), post.hidesIdentityOf(row.authorId()), viewerIsAuthor);
        AuthorView replyTo = row.replyToUserId() == null ? null
                : AuthorView.of(row.replyToUserId(), row.replyToName(), null, post.hidesIdentityOf(row.replyToUserId()),
                        viewer != null && row.replyToUserId().equals(viewer.id()));

        return new CommentView(
                row.id(),
                row.postId(),
                row.parentId(),
                author,
                replyTo,
                row.content(),
                deleted,
                row.editedAt() != null,
                row.upvoteCount(),
                row.downvoteCount(),
                row.score(),
                row.replyCount(),
                row.myVote(),
                !deleted && viewerIsAuthor,
                !deleted && (viewerIsAuthor || viewerModerates),
                row.createdAt(),
                replies);
    }
}
