package com.experio.core.profile;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.UUID;

/**
 * Computes {@link ProfileStats} on read with one SQL statement (two aggregate sub-queries).
 * <p>
 * Aggregating on read instead of keeping counters on the user row: profiles are read far less often
 * than posts, and both sub-queries are served by the existing author indexes
 * ({@code idx_posts_author}, {@code idx_comments_author}). If this ever gets hot, the same trigger
 * technique used for post counters can maintain these numbers too.
 */
@Repository
class ProfileStatsRepository {

    private static final String SQL = """
            SELECT p.post_count, p.upvotes, p.views, c.comment_count
            FROM (
                SELECT count(*)                       AS post_count,
                       coalesce(sum(upvote_count), 0) AS upvotes,
                       coalesce(sum(view_count), 0)   AS views
                FROM posts
                WHERE author_id = :userId AND is_anonymous = FALSE
            ) p
            CROSS JOIN (
                SELECT count(*) AS comment_count
                FROM comments cm
                JOIN posts po ON po.id = cm.post_id
                WHERE cm.author_id = :userId
                  AND cm.deleted_at IS NULL
                  -- on their own anonymous post the author's comments are shown anonymously too
                  AND NOT (po.is_anonymous AND po.author_id = cm.author_id)
            ) c
            """;

    private final NamedParameterJdbcTemplate jdbc;

    ProfileStatsRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    ProfileStats statsOf(UUID userId) {
        return jdbc.queryForObject(SQL, new MapSqlParameterSource("userId", userId),
                (rs, rowNum) -> new ProfileStats(
                        rs.getLong("post_count"),
                        rs.getLong("upvotes"),
                        rs.getLong("views"),
                        rs.getLong("comment_count")));
    }
}
