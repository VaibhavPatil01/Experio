package com.experio.core.comment;

import com.experio.core.common.events.IntegrationEvent;

import java.util.UUID;

/**
 * Someone commented or replied. Published inside the transaction and stored in the outbox; the
 * notification service will decide whom to notify. Carries ids only, never content, so it is safe to
 * log and small to serialize.
 *
 * @param postAuthorId        may be null (deleted account)
 * @param parentAuthorId      author of the thread's top-level comment, null for top-level comments
 * @param replyToUserId       the user a reply-to-reply addresses, or null
 * @param authorAnonymous     true when the comment is shown anonymously (the post author commenting on
 *                            their own anonymous post). Consumers must then not reveal
 *                            {@code commentAuthorId} to anyone, e.g. in "X replied to you"
 */
public record CommentAddedEvent(
        UUID commentId,
        UUID postId,
        UUID commentAuthorId,
        UUID postAuthorId,
        UUID parentAuthorId,
        UUID replyToUserId,
        boolean authorAnonymous
) implements IntegrationEvent {

    @Override
    public String eventType() {
        return "comment.added.v1";
    }

    @Override
    public String aggregateType() {
        return "comment";
    }

    @Override
    public UUID aggregateId() {
        return commentId;
    }
}
