package com.experio.notification.notifications;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.List;
import java.util.UUID;

@Service
class NotificationService {

    static final int DEFAULT_PAGE_SIZE = 20;

    private final NotificationRepository repository;
    private final Clock clock;

    NotificationService(NotificationRepository repository, Clock clock) {
        this.repository = repository;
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

    @Transactional
    void markRead(UUID notificationId, UUID recipientId) {
        if (!repository.markRead(notificationId, recipientId, clock.instant())) {
            throw new NotificationNotFoundException();
        }
    }

    @Transactional
    void markAllRead(UUID recipientId) {
        repository.markAllRead(recipientId, clock.instant());
    }
}
