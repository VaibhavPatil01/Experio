package com.experio.ai;

import org.apache.kafka.clients.producer.ProducerRecord;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.UUID;

import static com.experio.ai.TestcontainersConfiguration.USER_EVENTS;

/** Builds user events exactly as core-service publishes them (key = user id). */
public final class UserEvents {

    public static final String PROFILE_UPDATED = "profile.updated.v1";
    public static final String USER_DELETED = "user.deleted.v1";

    private UserEvents() {
    }

    public static ProducerRecord<String, String> profileUpdated(UUID userId, long version, String skillsJsonArray) {
        return record(userId.toString(), """
                {"userId":"%s","version":%d,"profile":{
                  "headline":"Backend engineer","about":null,"experienceMonths":18,
                  "skills":%s,"preferredRoles":["Backend Engineer"],
                  "workExperience":[{"title":"SDE-1","company":"Acme","description":"Payments team"}],
                  "education":[{"degree":"B.E.","fieldOfStudy":"Computer"}],
                  "projects":[],"certifications":[]
                }}
                """.formatted(userId, version, skillsJsonArray));
    }

    /** The user cleared everything that describes their interests. */
    public static ProducerRecord<String, String> profileEmptied(UUID userId, long version) {
        return record(userId.toString(), """
                {"userId":"%s","version":%d,"profile":{"experienceMonths":0,"skills":[],"preferredRoles":[],
                 "workExperience":[],"education":[],"projects":[],"certifications":[]}}
                """.formatted(userId, version));
    }

    /** The user deleted their account. */
    public static ProducerRecord<String, String> userDeleted(UUID userId) {
        return record(userId.toString(), USER_DELETED, "{\"userId\":\"%s\"}".formatted(userId));
    }

    public static ProducerRecord<String, String> record(String key, String value) {
        return record(key, PROFILE_UPDATED, value);
    }

    public static ProducerRecord<String, String> record(String key, String type, String value) {
        return withHeaders(new ProducerRecord<>(USER_EVENTS, key, value), type);
    }

    /**
     * The same record sent to one given partition. Records of one partition are consumed in order, so
     * once a later record there is seen processed, every earlier one is too ("nothing happened" becomes
     * something a test can wait for).
     */
    public static ProducerRecord<String, String> onPartition(ProducerRecord<String, String> record, int partition) {
        return withHeaders(new ProducerRecord<>(record.topic(), partition, record.key(), record.value()),
                new String(record.headers().lastHeader("ce_type").value(), StandardCharsets.UTF_8));
    }

    private static ProducerRecord<String, String> withHeaders(ProducerRecord<String, String> record, String type) {
        record.headers()
                .add("ce_specversion", bytes("1.0"))
                .add("ce_id", bytes(UUID.randomUUID().toString()))
                .add("ce_type", bytes(type))
                .add("ce_time", bytes(Instant.now().toString()))
                .add("content-type", bytes("application/json"));
        return record;
    }

    private static byte[] bytes(String value) {
        return value.getBytes(StandardCharsets.UTF_8);
    }
}
