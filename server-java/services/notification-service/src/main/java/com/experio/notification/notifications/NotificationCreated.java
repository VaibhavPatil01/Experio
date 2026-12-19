package com.experio.notification.notifications;

/**
 * In-process (Spring) event: a notification row was inserted in the current transaction.
 * Published only for rows that were really inserted, so a redelivered Kafka event pushes nothing.
 */
public record NotificationCreated(Notification notification) {
}
