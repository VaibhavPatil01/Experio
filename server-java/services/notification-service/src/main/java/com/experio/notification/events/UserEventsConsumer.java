package com.experio.notification.events;

import com.experio.notification.privacy.AccountEraser;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.util.UUID;

/**
 * Reads core-service's user events for one reason: "user.deleted.v1". Profile updates share the
 * topic and are skipped (this service does not keep profiles).
 * <p>
 * No inbox (processed_events) here: the erase is idempotent by itself, running it twice changes nothing.
 */
@Component
class UserEventsConsumer {

    static final String USER_DELETED = "user.deleted.v1";

    private final AccountEraser eraser;
    private final JsonMapper jsonMapper;
    private final Clock clock;

    UserEventsConsumer(AccountEraser eraser, JsonMapper jsonMapper, Clock clock) {
        this.eraser = eraser;
        this.jsonMapper = jsonMapper;
        this.clock = clock;
    }

    @KafkaListener(id = "user-events", idIsGroup = false, topics = "${experio.kafka.user-events-topic}")
    void onEvent(ConsumerRecord<String, String> record) {
        if (!USER_DELETED.equals(EventRecords.type(record))) {
            return;
        }
        UserDeleted event = jsonMapper.readValue(record.value(), UserDeleted.class);
        if (event.userId() == null || !event.userId().toString().equals(record.key())) {
            throw new InvalidEventException("user.deleted event without userId, or keyed by something else");
        }
        eraser.erase(event.userId(), EventRecords.occurredAt(record, clock));
    }

    record UserDeleted(UUID userId) {
    }
}
