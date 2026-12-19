package com.experio.notification.notifications;

/** Body of {@code GET /unread-count} and of the {@code /user/queue/unread-count} push: same shape on both channels. */
public record UnreadCount(long count) {
}
