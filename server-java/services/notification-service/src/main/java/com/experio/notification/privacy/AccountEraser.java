package com.experio.notification.privacy;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

/**
 * Erases what notification-service keeps about a user who deleted their account: their own
 * notifications, and their id as the actor ("X commented on your post") in other people's, which
 * then read as from "someone". Idempotent, so a redelivered deletion is harmless.
 */
@Service
public class AccountEraser {

    private static final Logger log = LoggerFactory.getLogger(AccountEraser.class);

    private final JdbcClient jdbc;

    AccountEraser(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * <b>Why the table lock.</b> The comment and match consumers insert notifications on other threads.
     * Without the lock, an insert that checked "is the recipient deleted?" just before the tombstone
     * was committed, and committed just after the DELETE below ran, would leave a notification behind.
     * SHARE ROW EXCLUSIVE waits for inserts already running to commit (so the DELETE sees them) and
     * makes new ones wait until this transaction commits (so they see the tombstone). It conflicts with
     * itself too, so two erases cannot deadlock. Deletions are rare and this takes milliseconds.
     */
    @Transactional
    public void erase(UUID userId, Instant deletedAt) {
        jdbc.sql("LOCK TABLE notifications IN SHARE ROW EXCLUSIVE MODE").update();
        jdbc.sql("INSERT INTO deleted_users (user_id, deleted_at) VALUES (:userId, :deletedAt) ON CONFLICT (user_id) DO NOTHING")
                .param("userId", userId)
                .param("deletedAt", OffsetDateTime.ofInstant(deletedAt, ZoneOffset.UTC))
                .update();
        int received = jdbc.sql("DELETE FROM notifications WHERE recipient_id = :userId")
                .param("userId", userId)
                .update();
        int caused = jdbc.sql("UPDATE notifications SET actor_id = NULL WHERE actor_id = :userId")
                .param("userId", userId)
                .update();
        log.info("Erased account {}: {} notifications deleted, {} no longer name them", userId, received, caused);
    }
}
