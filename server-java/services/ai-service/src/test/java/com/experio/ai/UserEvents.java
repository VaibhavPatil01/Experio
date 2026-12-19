package com.experio.ai;

import org.apache.kafka.clients.producer.ProducerRecord;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.UUID;

import static com.experio.ai.TestcontainersConfiguration.USER_EVENTS;

/** Builds "profile.updated.v1" records exactly as core-service publishes them (key = user id). */
public final class UserEvents {

    public static final String PROFILE_UPDATED = "profile.updated.v1";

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

    public static ProducerRecord<String, String> record(String key, String value) {
        ProducerRecord<String, String> record = new ProducerRecord<>(USER_EVENTS, key, value);
        record.headers()
                .add("ce_specversion", bytes("1.0"))
                .add("ce_id", bytes(UUID.randomUUID().toString()))
                .add("ce_type", bytes(PROFILE_UPDATED))
                .add("ce_time", bytes(Instant.now().toString()))
                .add("content-type", bytes("application/json"));
        return record;
    }

    private static byte[] bytes(String value) {
        return value.getBytes(StandardCharsets.UTF_8);
    }
}
