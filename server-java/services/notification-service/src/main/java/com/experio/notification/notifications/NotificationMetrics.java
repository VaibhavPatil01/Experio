package com.experio.notification.notifications;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * {@code experio.notifications.stored{type}}: notifications stored, per type. Counted AFTER the commit
 * (like the push): a rolled-back insert, or a duplicate Kafka delivery, is not counted.
 * <p>
 * Not "...created": Prometheus reserves the {@code _created} suffix (like {@code _total}, {@code _count})
 * and its client silently drops it from the name.
 * <p>
 * A business metric: "matches per hour" or "comments notified" show whether the features are used,
 * and a sudden drop to zero shows a broken pipeline even when every HTTP metric looks healthy.
 */
@Component
class NotificationMetrics {

    private final MeterRegistry meters;

    NotificationMetrics(MeterRegistry meters) {
        this.meters = meters;
    }

    @TransactionalEventListener
    void onCreated(NotificationCreated event) {
        // Counter.builder(...).register() returns the existing counter for the same name and tags
        Counter.builder("experio.notifications.stored")
                .description("Notifications stored, by type")
                .tag("type", event.notification().type().name())
                .register(meters)
                .increment();
    }
}
