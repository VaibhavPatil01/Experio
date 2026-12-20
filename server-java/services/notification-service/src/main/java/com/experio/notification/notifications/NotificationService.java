package com.experio.notification.notifications;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.List;
import java.util.UUID;

@Service
class NotificationService {

    static final int DEFAULT_PAGE_SIZE = 20;

    private final NotificationRepository repository;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    NotificationService(NotificationRepository repository, ApplicationEventPublisher events, Clock clock) {
        this.repository = repository;
        this.events = events;
        this.clock = clock;
    }

    /** Fetches one row more than asked: if it exists, there is a next page. */
    @Transactional(readOnly = true)
    NotificationPage list(UUID recipientId, boolean unreadOnly, Integer requestedLimit, String cursor) {
        int limit = requestedLimit == null ? DEFAULT_PAGE_SIZE : requestedLimit;
        List<Notification> rows = repository.page(recipientId, unreadOnly, NotificationCursor.decodeOrNull(cursor), limit + 1);

        boolean hasNext = rows.size() > limit;
        List<Notification> page = hasNext ? rows.subList(0, limit) : rows;
        return new NotificationPage(
                page.stream().map(NotificationResponse::from).toList(),
                hasNext ? NotificationCursor.after(page.getLast()).encode() : null);
    }

    @Transactional(readOnly = true)
    long unreadCount(UUID recipientId) {
        return repository.unreadCount(recipientId);
    }

    /** The event lets the user's other open tabs update their badge too. */
    @Transactional
    void markRead(UUID notificationId, UUID recipientId) {
        if (!repository.markRead(notificationId, recipientId, clock.instant())) {
            throw new NotificationNotFoundException();
        }
        events.publishEvent(new NotificationsRead(recipientId));
    }

    /**
     * Only the recipient can delete. Deleting an unread one changes the badge, so the other open tabs
     * are told (the same event as "read": it pushes the new unread count).
     */
    @Transactional
    void delete(UUID notificationId, UUID recipientId) {
        if (!repository.delete(notificationId, recipientId)) {
            throw new NotificationNotFoundException();
        }
        events.publishEvent(new NotificationsRead(recipientId));
    }

    @Transactional
    void markAllRead(UUID recipientId) {
        if (repository.markAllRead(recipientId, clock.instant()) > 0) {
            events.publishEvent(new NotificationsRead(recipientId));
        }
    }
}
