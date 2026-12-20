package com.experio.core.comment;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Read side of comments and comment votes, in SQL.
 * <p>
 * Loading a page of comments with their first replies takes exactly two queries, whatever the page
 * size: one for the top-level comments, one window-function query for all their reply previews
 * (instead of one replies query per comment, the classic N+1).
 */
@Repository
class CommentQueryRepository {

    private static final String COLUMNS = """
            SELECT c.id, c.post_id, c.parent_id, c.author_id, u.display_name AS author_name, u.avatar_url AS author_avatar,
                   c.reply_to_user_id, ru.display_name AS reply_to_name, c.content,
                   c.upvote_count, c.downvote_count, c.score, c.reply_count,
                   c.edited_at, c.deleted_at, c.created_at,
                   mv.value AS my_vote""";

    // :viewerId may be NULL: then the vote join simply matches nothing
    private static final String FROM = """

            FROM comments c
            LEFT JOIN users u  ON u.id  = c.author_id
            LEFT JOIN users ru ON ru.id = c.reply_to_user_id
            LEFT JOIN comment_votes mv ON mv.comment_id = c.id AND mv.user_id = :viewerId
            """;

    private final NamedParameterJdbcTemplate jdbc;

    CommentQueryRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    Optional<PostContext> postContext(UUID postId) {
        return jdbc.query("SELECT id, author_id, is_anonymous FROM posts WHERE id = :postId",
                        new MapSqlParameterSource("postId", postId),
                        (rs, rowNum) -> new PostContext(rs.getObject("id", UUID.class),
                                rs.getObject("author_id", UUID.class), rs.getBoolean("is_anonymous")))
                .stream().findFirst();
    }

    Optional<CommentRow> findRow(UUID commentId, UUID viewerId) {
        String sql = COLUMNS + FROM + "WHERE c.id = :commentId";
        return jdbc.query(sql, params(viewerId).addValue("commentId", commentId), (rs, rowNum) -> mapRow(rs))
                .stream().findFirst();
    }

    /**
     * Top-level comments, newest first. A deleted comment stays only while it still has visible
     * replies (it is shown as "[deleted]" so the thread keeps its context).
     */
    List<CommentRow> topLevel(UUID postId, UUID viewerId, CommentCursor after, int fetchSize) {
        MapSqlParameterSource params = params(viewerId).addValue("postId", postId).addValue("limit", fetchSize);
        String keyset = "";
        if (after != null) {
            keyset = "  AND (c.created_at, c.id) < (:cursorCreatedAt, :cursorId)\n";
            addCursor(params, after);
        }
        String sql = COLUMNS + FROM + """
                WHERE c.post_id = :postId
                  AND c.parent_id IS NULL
                  AND (c.deleted_at IS NULL OR c.reply_count > 0)
                """ + keyset + """
                ORDER BY c.created_at DESC, c.id DESC
                LIMIT :limit
                """;
        return jdbc.query(sql, params, (rs, rowNum) -> mapRow(rs));
    }

    /** Replies of one thread, oldest first (conversation order). */
    List<CommentRow> replies(UUID parentId, UUID viewerId, CommentCursor after, int fetchSize) {
        MapSqlParameterSource params = params(viewerId).addValue("parentId", parentId).addValue("limit", fetchSize);
        String keyset = "";
        if (after != null) {
            keyset = "  AND (c.created_at, c.id) > (:cursorCreatedAt, :cursorId)\n";
            addCursor(params, after);
        }
        String sql = COLUMNS + FROM + """
                WHERE c.parent_id = :parentId
                  AND c.deleted_at IS NULL
                """ + keyset + """
                ORDER BY c.created_at, c.id
                LIMIT :limit
                """;
        return jdbc.query(sql, params, (rs, rowNum) -> mapRow(rs));
    }

    /**
     * The first {@code perParent} replies of EACH given comment, in one query.
     * ROW_NUMBER() numbers the replies inside every parent's partition; the outer query keeps the
     * first N of each. A plain "LIMIT N" could not do this: it limits the whole result, not each group.
     */
    List<CommentRow> replyPreviews(Collection<UUID> parentIds, UUID viewerId, int perParent) {
        if (parentIds.isEmpty()) {
            return List.of();
        }
        String sql = "SELECT * FROM (\n" + COLUMNS + """
                ,
                       ROW_NUMBER() OVER (PARTITION BY c.parent_id ORDER BY c.created_at, c.id) AS rn
                """ + FROM + """
                WHERE c.parent_id IN (:parentIds)
                  AND c.deleted_at IS NULL
                ) ranked
                WHERE ranked.rn <= :perParent
                ORDER BY ranked.parent_id, ranked.created_at, ranked.id
                """;
        MapSqlParameterSource params = params(viewerId)
                .addValue("parentIds", parentIds)
                .addValue("perParent", perParent);
        return jdbc.query(sql, params, (rs, rowNum) -> mapRow(rs));
    }

    // ---------------------------------------------------------------- votes

    /** Same idempotent upsert as post votes; the trigger keeps comment counters in sync. */
    void upsertVote(UUID commentId, UUID userId, int value) {
        jdbc.update("""
                INSERT INTO comment_votes (comment_id, user_id, value)
                VALUES (:commentId, :userId, :value)
                ON CONFLICT (comment_id, user_id)
                DO UPDATE SET value = EXCLUDED.value, updated_at = now()
                WHERE comment_votes.value <> EXCLUDED.value
                """, voteParams(commentId, userId).addValue("value", value));
    }

    void deleteVote(UUID commentId, UUID userId) {
        jdbc.update("DELETE FROM comment_votes WHERE comment_id = :commentId AND user_id = :userId",
                voteParams(commentId, userId));
    }

    // ---------------------------------------------------------------- mapping

    private static MapSqlParameterSource params(UUID viewerId) {
        // Typed NULL: PostgreSQL must know the parameter is a uuid even when no viewer is logged in
        return new MapSqlParameterSource().addValue("viewerId", viewerId, java.sql.Types.OTHER);
    }

    private static MapSqlParameterSource voteParams(UUID commentId, UUID userId) {
        return new MapSqlParameterSource().addValue("commentId", commentId).addValue("userId", userId);
    }

    private static void addCursor(MapSqlParameterSource params, CommentCursor cursor) {
        params.addValue("cursorCreatedAt", OffsetDateTime.ofInstant(cursor.createdAt(), ZoneOffset.UTC));
        params.addValue("cursorId", cursor.id());
    }

    private static CommentRow mapRow(ResultSet rs) throws SQLException {
        return new CommentRow(
                rs.getObject("id", UUID.class),
                rs.getObject("post_id", UUID.class),
                rs.getObject("parent_id", UUID.class),
                rs.getObject("author_id", UUID.class),
                rs.getString("author_name"),
                rs.getString("author_avatar"),
                rs.getObject("reply_to_user_id", UUID.class),
                rs.getString("reply_to_name"),
                rs.getString("content"),
                rs.getInt("upvote_count"),
                rs.getInt("downvote_count"),
                rs.getInt("score"),
                rs.getInt("reply_count"),
                toInstant(rs.getObject("edited_at", OffsetDateTime.class)),
                toInstant(rs.getObject("deleted_at", OffsetDateTime.class)),
                rs.getObject("created_at", OffsetDateTime.class).toInstant(),
                rs.getObject("my_vote") == null ? null : rs.getInt("my_vote"));
    }

    private static java.time.Instant toInstant(OffsetDateTime value) {
        return value == null ? null : value.toInstant();
    }
}
