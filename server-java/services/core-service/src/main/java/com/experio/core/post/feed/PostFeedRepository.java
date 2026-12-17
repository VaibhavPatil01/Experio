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

    private static final String SELECT = """
            SELECT p.id, p.title, p.role, p.post_type, p.summary, left(p.content_text, 240) AS excerpt,
                   p.difficulty, p.interview_result, p.rating, p.technologies, p.tags, p.is_anonymous,
                   p.upvote_count, p.downvote_count, p.score, p.comment_count, p.view_count, p.created_at,
                   c.id AS company_id, c.name AS company_name, c.slug AS company_slug,
                   u.id AS author_id, u.display_name AS author_name
            FROM posts p
            JOIN companies c ON c.id = p.company_id
            LEFT JOIN users u ON u.id = p.author_id
            """;

    private final NamedParameterJdbcTemplate jdbc;

    PostFeedRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    List<PostFeedRow> find(PostFeedCriteria criteria) {
        List<String> where = new ArrayList<>();
        MapSqlParameterSource params = new MapSqlParameterSource();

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

        String sql = SELECT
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
                rs.getString("author_name"));
    }

    private static List<String> textArray(ResultSet rs, String column) throws SQLException {
        Array array = rs.getArray(column);
        return array == null ? List.of() : List.of((String[]) array.getArray());
    }
}
