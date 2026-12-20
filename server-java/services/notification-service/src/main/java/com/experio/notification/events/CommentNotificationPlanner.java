package com.experio.notification.events;

import com.experio.notification.notifications.Notification;
import com.experio.notification.notifications.NotificationType;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Who gets notified about a new comment. Pure logic (no Spring, no database), so every rule is a
 * plain unit test.
 * <ul>
 *   <li>Top-level comment: the post's author.</li>
 *   <li>Reply: the user it directly answers ({@code replyToUserId}, for a reply to a reply) and the
 *       author of the thread's comment. The post author is not told about every reply (too noisy).</li>
 *   <li>Never the commenter themself; at most one notification per person per event.</li>
 *   <li>Anonymous commenter: the notification carries no actor, so it cannot reveal who wrote it.</li>
 * </ul>
 */
final class CommentNotificationPlanner {

    private CommentNotificationPlanner() {
    }

    static List<Notification> plan(UUID eventId, Instant occurredAt, CommentAddedPayload event) {
        Map<UUID, NotificationType> recipients = new LinkedHashMap<>();
        if (event.isReply()) {
            add(recipients, event.replyToUserId(), NotificationType.COMMENT_REPLIED, event);
            add(recipients, event.parentAuthorId(), NotificationType.COMMENT_REPLIED, event);
        } else {
            add(recipients, event.postAuthorId(), NotificationType.POST_COMMENTED, event);
        }

        UUID actorId = event.isAnonymous() ? null : event.commentAuthorId();
        return recipients.entrySet().stream()
                .map(entry -> new Notification(
                        UUID.randomUUID(),
                        entry.getKey(),
                        entry.getValue(),
                        actorId,
                        event.postId(),
                        event.commentId(),
                        null,
                        eventId,
                        null,
                        occurredAt))
                .toList();
    }

    private static void add(Map<UUID, NotificationType> recipients, UUID recipient, NotificationType type,
                            CommentAddedPayload event) {
        // null: deleted account / not applicable. putIfAbsent: the first (most specific) reason wins.
        if (recipient != null && !recipient.equals(event.commentAuthorId())) {
            recipients.putIfAbsent(recipient, type);
        }
    }
}
