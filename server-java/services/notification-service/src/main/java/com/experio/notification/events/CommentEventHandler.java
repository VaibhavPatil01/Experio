package com.experio.notification.events;

import com.experio.notification.notifications.Notification;
import com.experio.notification.notifications.NotificationCreated;
import com.experio.notification.notifications.NotificationRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Idempotent consumer: "remember the event id" and "create its notifications" commit together, in one
 * database transaction. Then, after this method returns, the Kafka offset is committed.
 * <ul>
 *   <li>Crash before the DB commit: nothing was stored, the event is redelivered and processed.</li>
 *   <li>Crash after the DB commit, before the offset commit: the event is redelivered, and
 *       {@code markProcessed} returns false, so nothing happens twice.</li>
 * </ul>
 * At-least-once delivery + idempotent processing = effectively exactly-once results.
 * <p>
 * Each inserted row also raises a {@link NotificationCreated} event; the real-time push listens to it
 * AFTER the commit, so users are never shown a notification that was rolled back.
 */
@Service
class CommentEventHandler {

    private static final Logger log = LoggerFactory.getLogger(CommentEventHandler.class);

    private final ProcessedEventRepository processedEvents;
    private final NotificationRepository notifications;
    private final ApplicationEventPublisher events;

    CommentEventHandler(ProcessedEventRepository processedEvents, NotificationRepository notifications,
                        ApplicationEventPublisher events) {
        this.processedEvents = processedEvents;
        this.notifications = notifications;
        this.events = events;
    }

    @Transactional
    void handle(UUID eventId, Instant occurredAt, CommentAddedPayload event) {
        if (!processedEvents.markProcessed(eventId, CommentAddedPayload.TYPE)) {
            log.debug("Skipping duplicate event {}", eventId);
            return;
        }
        List<Notification> planned = CommentNotificationPlanner.plan(eventId, occurredAt, event);
        for (Notification notification : planned) {
            if (notifications.insertIfAbsent(notification)) {
                events.publishEvent(new NotificationCreated(notification));
            }
        }
        log.debug("Event {} created {} notification(s)", eventId, planned.size());
    }
}
