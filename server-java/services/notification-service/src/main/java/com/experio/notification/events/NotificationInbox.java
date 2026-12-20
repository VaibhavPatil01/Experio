package com.experio.notification.events;

import com.experio.notification.notifications.Notification;
import com.experio.notification.notifications.NotificationCreated;
import com.experio.notification.notifications.NotificationRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

/**
 * Idempotent consumer, shared by every event type: "remember the event id" and "store its
 * notifications" commit together, in one database transaction. Then, after this method returns, the
 * Kafka offset is committed.
 * <ul>
 *   <li>Crash before the DB commit: nothing was stored, the event is redelivered and processed.</li>
 *   <li>Crash after the DB commit, before the offset commit: the event is redelivered, and
 *       {@code markProcessed} returns false, so nothing happens twice.</li>
 * </ul>
 * At-least-once delivery + idempotent processing = effectively exactly-once results.
 * <p>
 * Each inserted row also raises a {@link NotificationCreated} event; the real-time push listens to it
 * AFTER the commit, so users are never shown a notification that was rolled back.
 * <p>
 * Deciding WHO gets notified is not done here: a planner per event type does it (pure functions,
 * unit-tested), and the consumers pass its result in.
 */
@Service
class NotificationInbox {

    private static final Logger log = LoggerFactory.getLogger(NotificationInbox.class);

    private final ProcessedEventRepository processedEvents;
    private final NotificationRepository notifications;
    private final ApplicationEventPublisher events;

    NotificationInbox(ProcessedEventRepository processedEvents, NotificationRepository notifications,
                      ApplicationEventPublisher events) {
        this.processedEvents = processedEvents;
        this.notifications = notifications;
        this.events = events;
    }

    /** @return how many notifications were stored (0 for a duplicate delivery) */
    @Transactional
    int accept(UUID eventId, String eventType, List<Notification> planned) {
        if (!processedEvents.markProcessed(eventId, eventType)) {
            log.debug("Skipping duplicate {} event {}", eventType, eventId);
            return 0;
        }
        int stored = 0;
        for (Notification notification : planned) {
            if (notifications.insertIfAbsent(notification)) {
                events.publishEvent(new NotificationCreated(notification));
                stored++;
            }
        }
        log.debug("{} event {} created {} notification(s)", eventType, eventId, stored);
        return stored;
    }
}
