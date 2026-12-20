package com.experio.notification.events;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.util.UUID;

/**
 * Reads core-service's comment events. The CloudEvents headers say what each record is, so the
 * payload is only parsed for types this service understands.
 * <p>
 * Unknown event types are skipped on purpose (forward compatibility): core-service may start
 * publishing new types on this topic at any time, and that must not break or block this consumer.
 */
@Component
class CommentEventsConsumer {

    private static final Logger log = LoggerFactory.getLogger(CommentEventsConsumer.class);

    private final NotificationInbox inbox;
    private final JsonMapper jsonMapper;
    private final Clock clock;

    CommentEventsConsumer(NotificationInbox inbox, JsonMapper jsonMapper, Clock clock) {
        this.inbox = inbox;
        this.jsonMapper = jsonMapper;
        this.clock = clock;
    }

    // idIsGroup = false: the id only names the listener container; the consumer group stays
    // spring.kafka.consumer.group-id (one group per service, so every service gets every event).
    @KafkaListener(id = "comment-events", idIsGroup = false, topics = "${experio.kafka.comment-events-topic}")
    void onEvent(ConsumerRecord<String, String> record) {
        String type = EventRecords.type(record);
        if (!CommentAddedPayload.TYPE.equals(type)) {
            log.debug("Ignoring event type {} at {}-{}@{}", type, record.topic(), record.partition(), record.offset());
            return;
        }

        UUID eventId = EventRecords.eventId(record);
        CommentAddedPayload payload = jsonMapper.readValue(record.value(), CommentAddedPayload.class).validated();
        inbox.accept(eventId, CommentAddedPayload.TYPE,
                CommentNotificationPlanner.plan(eventId, EventRecords.occurredAt(record, clock), payload));
    }
}
