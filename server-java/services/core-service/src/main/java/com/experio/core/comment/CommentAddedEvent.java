package com.experio.core.comment;

import java.util.UUID;

/**
 * Domain event: someone commented or replied. Published inside the transaction; future listeners
 * (notifications via the outbox + Kafka) will decide whom to notify. Carries IDs only, never content,
 * so it is safe to log and small to serialize.
 *
 * @param postAuthorId        may be null (deleted account)
 * @param parentAuthorId      author of the thread's top-level comment, null for top-level comments
 * @param replyToUserId       the user a reply-to-reply addresses, or null
 */
public record CommentAddedEvent(
        UUID commentId,
        UUID postId,
        UUID commentAuthorId,
        UUID postAuthorId,
        UUID parentAuthorId,
        UUID replyToUserId
) {
}
