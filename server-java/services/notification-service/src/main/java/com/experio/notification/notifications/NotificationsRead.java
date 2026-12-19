package com.experio.notification.notifications;

import java.util.UUID;

/** In-process (Spring) event: some of this user's notifications were marked as read. */
record NotificationsRead(UUID recipientId) {
}
