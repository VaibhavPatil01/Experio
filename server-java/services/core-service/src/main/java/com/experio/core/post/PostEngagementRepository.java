package com.experio.core.post;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Votes and bookmarks in plain SQL. They are pure link rows (no behaviour, no lifecycle), so an
 * upsert statement is simpler and safer than loading entities. Vote counters on posts are kept in
 * sync by the trg_post_votes_counters trigger in the same transaction.
 */
@Repository
class PostEngagementRepository {

    private final NamedParameterJdbcTemplate jdbc;

    PostEngagementRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Insert-or-update in ONE statement. Concurrent requests by the same user serialize on the
     * primary-key row, so double clicks can never create two votes. The WHERE skips no-op updates,
     * which makes repeating the same vote idempotent (no row change, trigger does not fire).
     */
    void upsertVote(UUID postId, UUID userId, int value) {
        String sql = """
                INSERT INTO post_votes (post_id, user_id, value)
                VALUES (:postId, :userId, :value)
                ON CONFLICT (post_id, user_id)
                DO UPDATE SET value = EXCLUDED.value, updated_at = now()
                WHERE post_votes.value <> EXCLUDED.value
                """;
        try {
            jdbc.update(sql, params(postId, userId).addValue("value", value));
        } catch (DataIntegrityViolationException missingPostOrUser) {
            throw new PostNotFoundException(postId);
        }
    }

    void deleteVote(UUID postId, UUID userId) {
        jdbc.update("DELETE FROM post_votes WHERE post_id = :postId AND user_id = :userId", params(postId, userId));
    }

    void addBookmark(UUID postId, UUID userId) {
        String sql = """
                INSERT INTO post_bookmarks (user_id, post_id) VALUES (:userId, :postId)
                ON CONFLICT (user_id, post_id) DO NOTHING
                """;
        try {
            jdbc.update(sql, params(postId, userId));
        } catch (DataIntegrityViolationException missingPostOrUser) {
            throw new PostNotFoundException(postId);
        }
    }

    void removeBookmark(UUID postId, UUID userId) {
        jdbc.update("DELETE FROM post_bookmarks WHERE post_id = :postId AND user_id = :userId", params(postId, userId));
    }

    boolean postExists(UUID postId) {
        Boolean exists = jdbc.queryForObject("SELECT EXISTS (SELECT 1 FROM posts WHERE id = :postId)",
                new MapSqlParameterSource("postId", postId), Boolean.class);
        return Boolean.TRUE.equals(exists);
    }

    /** Current counts plus this user's vote, read after the change (the trigger already ran). */
    Optional<VoteResult> voteResult(UUID postId, UUID userId) {
        String sql = """
                SELECT p.upvote_count, p.downvote_count, p.score, v.value AS my_vote
                FROM posts p
                LEFT JOIN post_votes v ON v.post_id = p.id AND v.user_id = :userId
                WHERE p.id = :postId
                """;
        List<VoteResult> rows = jdbc.query(sql, params(postId, userId), (rs, rowNum) -> new VoteResult(
                rs.getInt("upvote_count"),
                rs.getInt("downvote_count"),
                rs.getInt("score"),
                rs.getObject("my_vote") == null ? null : rs.getInt("my_vote")));
        return rows.stream().findFirst();
    }

    ViewerState viewerState(UUID postId, UUID userId) {
        String sql = """
                SELECT (SELECT value FROM post_votes WHERE post_id = :postId AND user_id = :userId) AS my_vote,
                       EXISTS (SELECT 1 FROM post_bookmarks WHERE post_id = :postId AND user_id = :userId) AS bookmarked
                """;
        return jdbc.queryForObject(sql, params(postId, userId), (rs, rowNum) -> new ViewerState(
                rs.getObject("my_vote") == null ? null : rs.getInt("my_vote"),
                rs.getBoolean("bookmarked")));
    }

    private static MapSqlParameterSource params(UUID postId, UUID userId) {
        return new MapSqlParameterSource().addValue("postId", postId).addValue("userId", userId);
    }
}
