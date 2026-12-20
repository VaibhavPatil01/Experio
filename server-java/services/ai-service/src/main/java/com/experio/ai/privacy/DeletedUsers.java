package com.experio.ai.privacy;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

/** Ids of deleted accounts (see V3): nothing new may be stored for them. */
@Repository
public class DeletedUsers {

    private final JdbcClient jdbc;

    DeletedUsers(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Idempotent: a redelivered deletion keeps the first timestamp. */
    void remember(UUID userId, Instant deletedAt) {
        jdbc.sql("INSERT INTO deleted_users (user_id, deleted_at) VALUES (:userId, :deletedAt) ON CONFLICT (user_id) DO NOTHING")
                .param("userId", userId)
                .param("deletedAt", OffsetDateTime.ofInstant(deletedAt, ZoneOffset.UTC))
                .update();
    }

    public boolean isDeleted(UUID userId) {
        return jdbc.sql("SELECT EXISTS (SELECT 1 FROM deleted_users WHERE user_id = :userId)")
                .param("userId", userId)
                .query(Boolean.class)
                .single();
    }

    /** Call before storing anything for the caller of a request. */
    public void requireActive(UUID userId) {
        if (isDeleted(userId)) {
            throw new AccountDeletedException();
        }
    }
}
