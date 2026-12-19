package com.experio.ai.users;

import com.experio.ai.events.EventRecords;
import com.experio.ai.events.InvalidEventException;
import com.experio.ai.vector.VectorIndex;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.util.UUID;

/** Keeps each user's profile embedding in sync with core-service ("profile.updated.v1"). */
@Component
class UserEventsConsumer {

    static final String PROFILE_UPDATED = "profile.updated.v1";

    private static final Logger log = LoggerFactory.getLogger(UserEventsConsumer.class);

    private final UserIndex index;
    private final JsonMapper jsonMapper;

    UserEventsConsumer(UserIndex index, JsonMapper jsonMapper) {
        this.index = index;
        this.jsonMapper = jsonMapper;
    }

    @KafkaListener(id = "user-events", idIsGroup = false, topics = "${experio.kafka.user-events-topic}")
    void onEvent(ConsumerRecord<String, String> record) {
        String type = EventRecords.type(record);
        if (!PROFILE_UPDATED.equals(type)) {
            log.debug("Ignoring event type {} at {}-{}@{}", type, record.topic(), record.partition(), record.offset());
            return;
        }
        ProfileUpdated event = jsonMapper.readValue(record.value(), ProfileUpdated.class).validated();
        EventRecords.requireKey(record, event.userId());
        if (event.profile() == null) {
            // Events written before core-service added the profile carry only userId and version: a
            // known older shape, not a broken event. Nothing to index; the next profile change will be.
            log.info("Skipping profile.updated of {} v{} without profile data", event.userId(), event.version());
            return;
        }
        VectorIndex.Outcome outcome = index.update(event.userId(), event.version(), event.profile());
        log.debug("Profile of {} v{}: {}", event.userId(), event.version(), outcome);
    }

    record ProfileUpdated(UUID userId, long version, ProfileSnapshot profile) {
        ProfileUpdated validated() {
            if (userId == null) {
                throw new InvalidEventException("profile.updated event without userId");
            }
            return this;
        }
    }
}
