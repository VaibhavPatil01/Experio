package com.experio.ai.users;

import com.experio.ai.events.EventRecords;
import com.experio.ai.events.InvalidEventException;
import com.experio.ai.privacy.AccountEraser;
import com.experio.ai.privacy.DeletedUsers;
import com.experio.ai.vector.VectorIndex;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.util.UUID;

/**
 * Follows the users of core-service: keeps each profile embedding in sync ("profile.updated.v1") and
 * erases everything about a user who deleted their account ("user.deleted.v1").
 * <p>
 * Both arrive on one topic with the user id as key, so Kafka delivers them in the order they happened.
 */
@Component
class UserEventsConsumer {

    static final String PROFILE_UPDATED = "profile.updated.v1";
    static final String USER_DELETED = "user.deleted.v1";

    private static final Logger log = LoggerFactory.getLogger(UserEventsConsumer.class);

    private final UserIndex index;
    private final AccountEraser eraser;
    private final DeletedUsers deletedUsers;
    private final JsonMapper jsonMapper;

    UserEventsConsumer(UserIndex index, AccountEraser eraser, DeletedUsers deletedUsers, JsonMapper jsonMapper) {
        this.index = index;
        this.eraser = eraser;
        this.deletedUsers = deletedUsers;
        this.jsonMapper = jsonMapper;
    }

    @KafkaListener(id = "user-events", idIsGroup = false, topics = "${experio.kafka.user-events-topic}")
    void onEvent(ConsumerRecord<String, String> record) {
        String type = EventRecords.type(record);
        switch (type) {
            case PROFILE_UPDATED -> profileUpdated(record);
            case USER_DELETED -> userDeleted(record);
            case null, default -> log.debug("Ignoring event type {} at {}-{}@{}",
                    type, record.topic(), record.partition(), record.offset());
        }
    }

    private void userDeleted(ConsumerRecord<String, String> record) {
        UserDeleted event = jsonMapper.readValue(record.value(), UserDeleted.class).validated();
        EventRecords.requireKey(record, event.userId());
        eraser.erase(event.userId());
    }

    private void profileUpdated(ConsumerRecord<String, String> record) {
        ProfileUpdated event = jsonMapper.readValue(record.value(), ProfileUpdated.class).validated();
        EventRecords.requireKey(record, event.userId());
        if (event.profile() == null) {
            // Events written before core-service added the profile carry only userId and version: a
            // known older shape, not a broken event. Nothing to index; the next profile change will be.
            log.info("Skipping profile.updated of {} v{} without profile data", event.userId(), event.version());
            return;
        }
        if (deletedUsers.isDeleted(event.userId())) {
            // Only a replay of the topic can bring an update after the deletion; it must not recreate the vector
            log.info("Skipping profile.updated of deleted account {}", event.userId());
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

    record UserDeleted(UUID userId) {
        UserDeleted validated() {
            if (userId == null) {
                throw new InvalidEventException("user.deleted event without userId");
            }
            return this;
        }
    }
}
