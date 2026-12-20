package com.experio.ai.chat;

import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static com.experio.ai.chat.SqlTimes.instant;
import static com.experio.ai.chat.SqlTimes.timestamp;

/**
 * Every read and change that comes from a request filters by {@code user_id}: a session id from the
 * URL is only ever looked up together with the caller's id, so guessing someone else's id finds nothing.
 */
@Repository
class ChatSessionRepository {

    private static final RowMapper<ChatSession> ROW_MAPPER = (rs, rowNum) -> new ChatSession(
            rs.getObject("id", UUID.class),
            rs.getObject("user_id", UUID.class),
            rs.getString("title"),
            rs.getBoolean("pinned"),
            rs.getString("summary"),
            rs.getLong("summarized_through"),
            instant(rs.getObject("created_at", OffsetDateTime.class)),
            instant(rs.getObject("updated_at", OffsetDateTime.class)));

    private final JdbcClient jdbc;

    ChatSessionRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    void insert(ChatSession session) {
        jdbc.sql("""
                        INSERT INTO chat_sessions (id, user_id, title, pinned, created_at, updated_at)
                        VALUES (:id, :userId, :title, :pinned, :createdAt, :updatedAt)
                        """)
                .param("id", session.id())
                .param("userId", session.userId())
                .param("title", session.title())
                .param("pinned", session.pinned())
                .param("createdAt", timestamp(session.createdAt()))
                .param("updatedAt", timestamp(session.updatedAt()))
                .update();
    }

    Optional<ChatSession> findOwned(UUID id, UUID userId) {
        return jdbc.sql("SELECT * FROM chat_sessions WHERE id = :id AND user_id = :userId AND deleted_at IS NULL")
                .param("id", id)
                .param("userId", userId)
                .query(ROW_MAPPER)
                .optional();
    }

    /** For background work (summaries), where there is no caller to check against. */
    Optional<ChatSession> find(UUID id) {
        return jdbc.sql("SELECT * FROM chat_sessions WHERE id = :id")
                .param("id", id)
                .query(ROW_MAPPER)
                .optional();
    }

    /**
     * Pinned first, then most recently active. Keyset pagination like the other lists; the position is
     * the full sort key (pinned, updated_at, id), so ties never skip or repeat a row.
     *
     * @param titleContains optional case-insensitive search in titles
     */
    List<ChatSession> page(UUID userId, String titleContains, ChatSessionCursor after, int limit) {
        String sql = "SELECT * FROM chat_sessions WHERE user_id = :userId AND deleted_at IS NULL"
                + (titleContains != null ? " AND title ILIKE :pattern ESCAPE '\\'" : "")
                + (after != null ? " AND (pinned, updated_at, id) < (:afterPinned, :afterUpdatedAt, :afterId)" : "")
                + " ORDER BY pinned DESC, updated_at DESC, id DESC LIMIT :limit";

        JdbcClient.StatementSpec statement = jdbc.sql(sql)
                .param("userId", userId)
                .param("limit", limit);
        if (titleContains != null) {
            statement = statement.param("pattern", "%" + escapeLike(titleContains) + "%");
        }
        if (after != null) {
            statement = statement
                    .param("afterPinned", after.pinned())
                    .param("afterUpdatedAt", timestamp(after.updatedAt()))
                    .param("afterId", after.id());
        }
        return statement.query(ROW_MAPPER).list();
    }

    /** Only the given fields change; null means "keep". Not "activity", so updated_at stays. */
    Optional<ChatSession> update(UUID id, UUID userId, String title, Boolean pinned) {
        return jdbc.sql("""
                        UPDATE chat_sessions
                        SET title = coalesce(:title, title), pinned = coalesce(:pinned, pinned)
                        WHERE id = :id AND user_id = :userId AND deleted_at IS NULL
                        RETURNING *
                        """)
                .param("id", id)
                .param("userId", userId)
                .param("title", title)
                .param("pinned", pinned)
                .query(ROW_MAPPER)
                .optional();
    }

    /** Into the bin: hidden everywhere, restorable until {@link #purgeDeletedBefore} removes it. */
    boolean delete(UUID id, UUID userId, Instant now) {
        return jdbc.sql("UPDATE chat_sessions SET deleted_at = :now WHERE id = :id AND user_id = :userId AND deleted_at IS NULL")
                .param("id", id)
                .param("userId", userId)
                .param("now", timestamp(now))
                .update() == 1;
    }

    /** Only from the bin, and only while it is still there (deleted after {@code cutoff}). */
    Optional<ChatSession> restore(UUID id, UUID userId, Instant cutoff) {
        return jdbc.sql("""
                        UPDATE chat_sessions SET deleted_at = NULL
                        WHERE id = :id AND user_id = :userId AND deleted_at IS NOT NULL AND deleted_at > :cutoff
                        RETURNING *
                        """)
                .param("id", id)
                .param("userId", userId)
                .param("cutoff", timestamp(cutoff))
                .query(ROW_MAPPER)
                .optional();
    }

    /** For good; the messages go with them (ON DELETE CASCADE). */
    int purgeDeletedBefore(Instant cutoff) {
        return jdbc.sql("DELETE FROM chat_sessions WHERE deleted_at < :cutoff")
                .param("cutoff", timestamp(cutoff))
                .update();
    }

    /** A new message: the conversation moves to the top, and gets a title if it has none yet. */
    void touch(UUID id, Instant now, String titleIfMissing) {
        jdbc.sql("UPDATE chat_sessions SET updated_at = :now, title = coalesce(title, :title) WHERE id = :id")
                .param("id", id)
                .param("now", timestamp(now))
                .param("title", titleIfMissing)
                .update();
    }

    void addUsage(UUID id, long promptTokens, long completionTokens) {
        jdbc.sql("""
                        UPDATE chat_sessions
                        SET prompt_tokens = prompt_tokens + :prompt, completion_tokens = completion_tokens + :completion
                        WHERE id = :id
                        """)
                .param("id", id)
                .param("prompt", promptTokens)
                .param("completion", completionTokens)
                .update();
    }

    /**
     * Optimistic concurrency: the summary is only saved if nobody else moved the boundary since it was
     * read. Two summaries running at once (two quick answers) cannot overwrite each other's work.
     *
     * @return false when another summary won
     */
    boolean saveSummary(UUID id, long expectedThrough, long newThrough, String summary) {
        return jdbc.sql("""
                        UPDATE chat_sessions SET summary = :summary, summarized_through = :newThrough
                        WHERE id = :id AND summarized_through = :expectedThrough
                        """)
                .param("id", id)
                .param("summary", summary)
                .param("newThrough", newThrough)
                .param("expectedThrough", expectedThrough)
                .update() == 1;
    }

    /** "50%" must search for a literal percent sign, not "50 followed by anything". */
    private static String escapeLike(String text) {
        return text.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }
}
