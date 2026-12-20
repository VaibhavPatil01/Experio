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
 * Reads ai-service's events: today "post.matched.v1" (a new post matches these users' profiles).
 * Same rules as {@link CommentEventsConsumer}: unknown types are skipped, processing is idempotent.
 * <p>
 * ai-service derives the event id from the post id, so if it announces the same post twice (it
 * consumed the post event twice), the second event has the same id and the inbox drops it.
 */
@Component
class AiEventsConsumer {

    private static final Logger log = LoggerFactory.getLogger(AiEventsConsumer.class);

    private final NotificationInbox inbox;
    private final JsonMapper jsonMapper;
    private final Clock clock;

    AiEventsConsumer(NotificationInbox inbox, JsonMapper jsonMapper, Clock clock) {
        this.inbox = inbox;
        this.jsonMapper = jsonMapper;
        this.clock = clock;
    }

    @KafkaListener(id = "ai-events", idIsGroup = false, topics = "${experio.kafka.ai-events-topic}")
    void onEvent(ConsumerRecord<String, String> record) {
        String type = EventRecords.type(record);
        if (!PostMatchedPayload.TYPE.equals(type)) {
            log.debug("Ignoring event type {} at {}-{}@{}", type, record.topic(), record.partition(), record.offset());
            return;
        }

        UUID eventId = EventRecords.eventId(record);
        PostMatchedPayload payload = jsonMapper.readValue(record.value(), PostMatchedPayload.class).validated();
        int stored = inbox.accept(eventId, PostMatchedPayload.TYPE,
                MatchNotificationPlanner.plan(eventId, EventRecords.occurredAt(record, clock), payload));
        log.debug("Post {} matched {} user(s), {} notified", payload.postId(), payload.matches().size(), stored);
    }
}
