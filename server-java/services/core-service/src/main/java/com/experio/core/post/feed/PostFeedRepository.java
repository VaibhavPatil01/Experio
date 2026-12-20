package com.experio.core.post.feed;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Array;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Read side of posts: the feed query in plain SQL (JDBC), while writes stay in JPA.
 * <p>
 * Why not JPA here: the feed needs PostgreSQL features JPQL does not speak (full-text
 * {@code @@}, array overlap {@code &&}, row-value keyset comparison) and returns a flat projection,
 * so there is nothing for Hibernate to manage. All SQL fragments are constants chosen by enum or
 * by which filters are present; every user value is a bind parameter, so there is no SQL injection.
 */
@Repository
class PostFeedRepository {

    private static final String COLUMNS = """
            SELECT p.id, p.title, p.role, p.post_type, p.summary, left(p.content_text, 240) AS excerpt,
                   p.difficulty, p.interview_result, p.rating, p.technologies, p.tags, p.is_anonymous,
                   p.upvote_count, p.downvote_count, p.score, p.comment_count, p.view_count, p.created_at,
                   c.id AS company_id, c.name AS company_name, c.slug AS company_slug,
                   u.id AS author_id, u.display_name AS author_name, u.avatar_url AS author_avatar""";

    private static final String FROM = """

            FROM posts p
            JOIN companies c ON c.id = p.company_id
            LEFT JOIN users u ON u.id = p.author_id
            """;

    // The viewer's own vote/bookmark per row: LEFT JOINs on the primary keys, so one index lookup each
    private static final String VIEWER_COLUMNS = ",\n       mv.value AS my_vote, (mb.post_id IS NOT NULL) AS bookmarked";
    private static final String VIEWER_JOINS = """
            LEFT JOIN post_votes mv ON mv.post_id = p.id AND mv.user_id = :viewerId
            LEFT JOIN post_bookmarks mb ON mb.post_id = p.id AND mb.user_id = :viewerId
            """;
    private static final String NO_VIEWER_COLUMNS = ",\n       NULL::smallint AS my_vote, FALSE AS bookmarked";

    private static final String BOOKMARKED_BY_JOIN =
            "JOIN post_bookmarks fb ON fb.post_id = p.id AND fb.user_id = :bookmarkedBy\n";

    private final NamedParameterJdbcTemplate jdbc;

    PostFeedRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    List<PostFeedRow> find(PostFeedCriteria criteria) {
        List<String> where = new ArrayList<>();
        MapSqlParameterSource params = new MapSqlParameterSource();

        StringBuilder select = new StringBuilder(COLUMNS);
        if (criteria.viewerId() != null) {
            select.append(VIEWER_COLUMNS).append(FROM).append(VIEWER_JOINS);
            params.addValue("viewerId", criteria.viewerId());
        } else {
            select.append(NO_VIEWER_COLUMNS).append(FROM);
        }
        if (criteria.bookmarkedBy() != null) {
            select.append(BOOKMARKED_BY_JOIN);
            params.addValue("bookmarkedBy", criteria.bookmarkedBy());
        }

        if (criteria.text() != null) {
            where.add("p.search_vector @@ websearch_to_tsquery('english', :text)");
            params.addValue("text", criteria.text());
        }
        if (!criteria.companySlugs().isEmpty()) {
            where.add("c.slug IN (:companySlugs)");
            params.addValue("companySlugs", criteria.companySlugs());
        }
        if (!criteria.rolesLowerCase().isEmpty()) {
            where.add("lower(p.role) IN (:roles)");
            params.addValue("roles", criteria.rolesLowerCase());
        }
        if (!criteria.postTypes().isEmpty()) {
            where.add("p.post_type IN (:postTypes)");
            params.addValue("postTypes", criteria.postTypes());
        }
        if (!criteria.technologies().isEmpty()) {
            // && = "arrays overlap" (any of the given technologies); served by the GIN index
            where.add("p.technologies && ARRAY[:technologies]::text[]");
            params.addValue("technologies", criteria.technologies());
        }
        if (criteria.minRating() != null) {
            where.add("p.rating >= :minRating");
            params.addValue("minRating", criteria.minRating());
        }
        if (criteria.authorId() != null) {
            where.add("p.author_id = :authorId");
            params.addValue("authorId", criteria.authorId());
        }
        if (!criteria.includeAnonymous()) {
            where.add("p.is_anonymous = FALSE");
        }
        if (criteria.after() != null) {
            where.add(criteria.sort().keysetCondition);
            params.addValue("cursorScore", criteria.after().score());
            params.addValue("cursorCreatedAt", OffsetDateTime.ofInstant(criteria.after().createdAt(), ZoneOffset.UTC));
            params.addValue("cursorId", criteria.after().id());
        }

        String sql = select
                + (where.isEmpty() ? "" : "WHERE " + String.join("\n  AND ", where) + "\n")
                + "ORDER BY " + criteria.sort().orderBy + "\n"
                + "LIMIT :limit";
        params.addValue("limit", criteria.fetchSize());

        return jdbc.query(sql, params, (rs, rowNum) -> mapRow(rs));
    }

    private static PostFeedRow mapRow(ResultSet rs) throws SQLException {
        return new PostFeedRow(
                rs.getObject("id", UUID.class),
                rs.getString("title"),
                rs.getString("role"),
                rs.getString("post_type"),
                rs.getString("summary"),
                rs.getString("excerpt"),
                rs.getString("difficulty"),
                rs.getString("interview_result"),
                rs.getObject("rating") == null ? null : rs.getShort("rating"),
                textArray(rs, "technologies"),
                textArray(rs, "tags"),
                rs.getBoolean("is_anonymous"),
                rs.getInt("upvote_count"),
                rs.getInt("downvote_count"),
                rs.getInt("score"),
                rs.getInt("comment_count"),
                rs.getLong("view_count"),
                rs.getObject("created_at", OffsetDateTime.class).toInstant(),
                rs.getObject("company_id", UUID.class),
                rs.getString("company_name"),
                rs.getString("company_slug"),
                rs.getObject("author_id", UUID.class),
                rs.getString("author_name"),
                rs.getString("author_avatar"),
                rs.getObject("my_vote") == null ? null : rs.getInt("my_vote"),
                rs.getBoolean("bookmarked"));
    }

    private static List<String> textArray(ResultSet rs, String column) throws SQLException {
        Array array = rs.getArray(column);
        return array == null ? List.of() : List.of((String[]) array.getArray());
    }
}
