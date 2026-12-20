package com.experio.notification.notifications;

import com.experio.notification.realtime.UserQueues;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

import java.util.UUID;

/**
 * Real-time delivery, the WebSocket counterpart of {@link NotificationController}.
 * <p>
 * {@code @TransactionalEventListener} runs only AFTER the transaction commits: if the insert rolls
 * back (and Kafka redelivers the event), nothing was pushed, so the user never sees a "ghost".
 * <p>
 * Pushing is best effort. A user who is offline, or misses a push while reconnecting, loads the
 * current state from the REST API when the page (re)connects; the database is the source of truth,
 * the socket is only a fast path. That is also why a push failure is logged and swallowed: it must
 * not fail the Kafka listener, whose work is already committed.
 */
@Component
class NotificationPusher {

    private static final Logger log = LoggerFactory.getLogger(NotificationPusher.class);

    private final SimpMessagingTemplate messaging;
    private final NotificationRepository repository;

    NotificationPusher(SimpMessagingTemplate messaging, NotificationRepository repository) {
        this.messaging = messaging;
        this.repository = repository;
    }

    @TransactionalEventListener
    void onCreated(NotificationCreated event) {
        Notification notification = event.notification();
        push(notification.recipientId(), UserQueues.NOTIFICATIONS, NotificationResponse.from(notification));
        pushUnreadCount(notification.recipientId());
    }

    @TransactionalEventListener
    void onRead(NotificationsRead event) {
        pushUnreadCount(event.recipientId());
    }

    private void pushUnreadCount(UUID recipientId) {
        try {
            push(recipientId, UserQueues.UNREAD_COUNT, new UnreadCount(repository.unreadCount(recipientId)));
        }
        catch (RuntimeException ex) {
            log.warn("Could not compute the unread count for {}", recipientId, ex);
        }
    }

    // The user name is the token's "sub" (see StompAuthChannelInterceptor), i.e. the user id
    private void push(UUID recipientId, String destination, Object payload) {
        try {
            messaging.convertAndSendToUser(recipientId.toString(), destination, payload);
        }
        catch (RuntimeException ex) {
            log.warn("Could not push {} to {}", destination, recipientId, ex);
        }
    }
}
