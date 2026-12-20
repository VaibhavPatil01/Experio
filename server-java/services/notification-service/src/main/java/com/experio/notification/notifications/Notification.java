package com.experio.notification.notifications;

import java.time.Instant;
import java.util.UUID;

/**
 * One row of {@code notifications}. A plain record: without JPA there is no entity lifecycle,
 * the repository maps rows to records and back.
 *
 * @param actorId      null when the actor must stay hidden (anonymous author) or there is none (a match)
 * @param matchPercent 0 - 100 for POST_MATCHED, null for every other type
 * @param readAt       null while unread
 */
public record Notification(
        UUID id,
        UUID recipientId,
        NotificationType type,
        UUID actorId,
        UUID postId,
        UUID commentId,
        Integer matchPercent,
        UUID sourceEventId,
        Instant readAt,
        Instant createdAt
) {
}
