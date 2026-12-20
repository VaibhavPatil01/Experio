package com.experio.notification.notifications;

import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.Types;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

/**
 * {@link JdbcClient} (Spring 6.1+): the fluent, modern face of JdbcTemplate. SQL stays visible,
 * parameters are always bound (never concatenated), rows map to records.
 * <p>
 * Every query filters by {@code recipient_id}: a user can only ever see or change their own rows,
 * even if they guess another notification's id.
 */
@Repository
public class NotificationRepository {

    private static final RowMapper<Notification> ROW_MAPPER = (rs, rowNum) -> new Notification(
            rs.getObject("id", UUID.class),
            rs.getObject("recipient_id", UUID.class),
            NotificationType.valueOf(rs.getString("type")),
            rs.getObject("actor_id", UUID.class),
            rs.getObject("post_id", UUID.class),
            rs.getObject("comment_id", UUID.class),
            rs.getObject("match_percent", Integer.class),
            rs.getObject("source_event_id", UUID.class),
            toInstant(rs.getObject("read_at", OffsetDateTime.class)),
            toInstant(rs.getObject("created_at", OffsetDateTime.class)));

    private final JdbcClient jdbc;

    NotificationRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** @return false when this event already produced a notification for this recipient */
    public boolean insertIfAbsent(Notification notification) {
        // Deleted accounts (see AccountEraser): an event read after the deletion must not notify the
        // erased user, nor name them as the actor. CASTs: in INSERT ... SELECT a NULL parameter has no
        // column to take its type from.
        return jdbc.sql("""
                        INSERT INTO notifications (id, recipient_id, type, actor_id, post_id, comment_id, match_percent,
                                                   source_event_id, created_at)
                        SELECT :id, :recipientId, :type,
                               CASE WHEN EXISTS (SELECT 1 FROM deleted_users WHERE user_id = CAST(:actorId AS uuid))
                                    THEN NULL ELSE CAST(:actorId AS uuid) END,
                               :postId, CAST(:commentId AS uuid), CAST(:matchPercent AS smallint),
                               :sourceEventId, :createdAt
                        WHERE NOT EXISTS (SELECT 1 FROM deleted_users WHERE user_id = :recipientId)
                        ON CONFLICT (source_event_id, recipient_id) DO NOTHING
                        """)
                .param("id", notification.id())
                .param("recipientId", notification.recipientId())
                .param("type", notification.type().name())
                .param("actorId", notification.actorId())
                .param("postId", notification.postId())
                .param("commentId", notification.commentId())
                .param("matchPercent", notification.matchPercent(), Types.SMALLINT)
                .param("sourceEventId", notification.sourceEventId())
                .param("createdAt", timestamp(notification.createdAt()))
                .update() == 1;
    }

    /** Newest first; {@code after} continues from a previous page (keyset, not OFFSET). */
    List<Notification> page(UUID recipientId, boolean unreadOnly, NotificationCursor after, int limit) {
        String sql = "SELECT * FROM notifications WHERE recipient_id = :recipientId"
                + (unreadOnly ? " AND read_at IS NULL" : "")
                + (after != null ? " AND (created_at, id) < (:afterCreatedAt, :afterId)" : "")
                + " ORDER BY created_at DESC, id DESC LIMIT :limit";

        JdbcClient.StatementSpec statement = jdbc.sql(sql)
                .param("recipientId", recipientId)
                .param("limit", limit);
        if (after != null) {
            statement = statement
                    .param("afterCreatedAt", timestamp(after.createdAt()))
                    .param("afterId", after.id());
        }
        return statement.query(ROW_MAPPER).list();
    }

    /** Filtered by recipient too: someone else's id finds nothing (404, not 403: no hint it exists). */
    boolean delete(UUID id, UUID recipientId) {
        return jdbc.sql("DELETE FROM notifications WHERE id = :id AND recipient_id = :recipientId")
                .param("id", id)
                .param("recipientId", recipientId)
                .update() == 1;
    }

    long unreadCount(UUID recipientId) {
        return jdbc.sql("SELECT count(*) FROM notifications WHERE recipient_id = :recipientId AND read_at IS NULL")
                .param("recipientId", recipientId)
                .query(Long.class)
                .single();
    }

    /**
     * Idempotent: an already read notification keeps its first {@code read_at}.
     *
     * @return false when no such notification belongs to this recipient
     */
    boolean markRead(UUID id, UUID recipientId, Instant now) {
        return jdbc.sql("""
                        UPDATE notifications SET read_at = coalesce(read_at, :now)
                        WHERE id = :id AND recipient_id = :recipientId
                        """)
                .param("id", id)
                .param("recipientId", recipientId)
                .param("now", timestamp(now))
                .update() == 1;
    }

    int markAllRead(UUID recipientId, Instant now) {
        return jdbc.sql("UPDATE notifications SET read_at = :now WHERE recipient_id = :recipientId AND read_at IS NULL")
                .param("recipientId", recipientId)
                .param("now", timestamp(now))
                .update();
    }

    // The PostgreSQL driver understands OffsetDateTime, not Instant
    private static OffsetDateTime timestamp(Instant instant) {
        return OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
    }

    private static Instant toInstant(OffsetDateTime value) {
        return value == null ? null : value.toInstant();
    }
}
