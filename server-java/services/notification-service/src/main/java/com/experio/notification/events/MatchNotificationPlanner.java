package com.experio.notification.events;

import com.experio.notification.notifications.Notification;
import com.experio.notification.notifications.NotificationType;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Who gets a POST_MATCHED notification. Pure logic, like {@link CommentNotificationPlanner}.
 * <ul>
 *   <li>Every matched user, once (a repeated user id keeps its first, i.e. best, match).</li>
 *   <li>No actor: it is not something a person did to you, and naming the author would break the
 *       anonymity of anonymous posts.</li>
 *   <li>The percentage is clamped to 0 - 100: the database refuses anything else, and one odd value
 *       must not make the whole event fail and land in the dead-letter topic.</li>
 * </ul>
 */
final class MatchNotificationPlanner {

    private MatchNotificationPlanner() {
    }

    static List<Notification> plan(UUID eventId, Instant occurredAt, PostMatchedPayload event) {
        Map<UUID, Integer> recipients = new LinkedHashMap<>();
        for (PostMatchedPayload.Match match : event.matches()) {
            if (match != null && match.userId() != null) {
                recipients.putIfAbsent(match.userId(), clamp(match.matchPercent()));
            }
        }
        return recipients.entrySet().stream()
                .map(entry -> new Notification(
                        UUID.randomUUID(),
                        entry.getKey(),
                        NotificationType.POST_MATCHED,
                        null,
                        event.postId(),
                        null,
                        entry.getValue(),
                        eventId,
                        null,
                        occurredAt))
                .toList();
    }

    private static Integer clamp(Integer percent) {
        return percent == null ? null : Math.max(0, Math.min(100, percent));
    }
}
