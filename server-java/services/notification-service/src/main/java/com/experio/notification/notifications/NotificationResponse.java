package com.experio.notification.notifications;

import java.time.Instant;
import java.util.UUID;

/**
 * Ids only: names and post titles belong to core-service. The client resolves them (and gets the
 * current values, e.g. after a rename), instead of this service storing copies that go stale.
 *
 * @param actorId      null when the actor is anonymous ("Someone") or there is none (POST_MATCHED)
 * @param matchPercent POST_MATCHED only: how well the post matches the reader's profile (0 - 100)
 */
public record NotificationResponse(
        UUID id,
        NotificationType type,
        UUID actorId,
        UUID postId,
        UUID commentId,
        Integer matchPercent,
        boolean read,
        Instant createdAt
) {

    static NotificationResponse from(Notification notification) {
        return new NotificationResponse(
                notification.id(),
                notification.type(),
                notification.actorId(),
                notification.postId(),
                notification.commentId(),
                notification.matchPercent(),
                notification.readAt() != null,
                notification.createdAt());
    }
}
