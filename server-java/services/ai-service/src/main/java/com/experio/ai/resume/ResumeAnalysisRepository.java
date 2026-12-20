package com.experio.ai.resume;

import com.experio.ai.chat.Citation;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Analyses, and the job queue built on the same table.
 * <p>
 * Requests read and delete only together with the caller's user id. The worker methods (claim,
 * complete, fail) work on any row: there is no caller, the row id comes from the queue itself.
 */
@Repository
class ResumeAnalysisRepository {

    private static final TypeReference<List<Citation>> CITATIONS = new TypeReference<>() {
    };

    private final JdbcClient jdbc;
    private final JsonMapper jsonMapper;
    private final RowMapper<ResumeAnalysis> rowMapper;

    ResumeAnalysisRepository(JdbcClient jdbc, JsonMapper jsonMapper) {
        this.jdbc = jdbc;
        this.jsonMapper = jsonMapper;
        this.rowMapper = (rs, rowNum) -> new ResumeAnalysis(
                rs.getObject("id", UUID.class),
                rs.getObject("user_id", UUID.class),
                ResumeAnalysis.Status.valueOf(rs.getString("status")),
                rs.getString("file_name"),
                rs.getString("resume_sha256"),
                rs.getString("resume_text"),
                rs.getString("target_role"),
                rs.getString("target_company"),
                rs.getString("job_description"),
                rs.getString("input_fingerprint"),
                rs.getString("report") == null ? null : jsonMapper.readValue(rs.getString("report"), ResumeReport.class),
                jsonMapper.readValue(rs.getString("cited_posts"), CITATIONS),
                rs.getString("error_code"),
                rs.getInt("attempts"),
                instant(rs.getObject("lease_until", OffsetDateTime.class)),
                rs.getString("quota_key"),
                instant(rs.getObject("created_at", OffsetDateTime.class)),
                instant(rs.getObject("updated_at", OffsetDateTime.class)),
                instant(rs.getObject("completed_at", OffsetDateTime.class)));
    }

    void insert(ResumeAnalysis analysis) {
        jdbc.sql("""
                        INSERT INTO resume_analyses (id, user_id, status, file_name, resume_sha256, resume_text,
                            target_role, target_company, job_description, input_fingerprint, quota_key,
                            created_at, updated_at)
                        VALUES (:id, :userId, :status, :fileName, :sha, :text, :role, :company, :jd, :fingerprint,
                            :quotaKey, :createdAt, :createdAt)
                        """)
                .param("id", analysis.id())
                .param("userId", analysis.userId())
                .param("status", analysis.status().name())
                .param("fileName", analysis.fileName())
                .param("sha", analysis.resumeSha256())
                .param("text", analysis.resumeText())
                .param("role", analysis.targetRole())
                .param("company", analysis.targetCompany())
                .param("jd", analysis.jobDescription())
                .param("fingerprint", analysis.inputFingerprint())
                .param("quotaKey", analysis.quotaKey())
                .param("createdAt", timestamp(analysis.createdAt()))
                .update();
    }

    Optional<ResumeAnalysis> findOwned(UUID id, UUID userId) {
        return jdbc.sql("SELECT * FROM resume_analyses WHERE id = :id AND user_id = :userId")
                .param("id", id)
                .param("userId", userId)
                .query(rowMapper)
                .optional();
    }

    /**
     * The newest analysis with exactly this input that is still useful: one in progress (a double click
     * must not pay twice) or one completed recently.
     */
    Optional<ResumeAnalysis> findReusable(UUID userId, String inputFingerprint, Instant completedAfter) {
        return jdbc.sql("""
                        SELECT * FROM resume_analyses
                        WHERE user_id = :userId AND input_fingerprint = :fingerprint
                          AND (status IN ('PENDING', 'PROCESSING') OR (status = 'COMPLETED' AND created_at > :after))
                        ORDER BY created_at DESC LIMIT 1
                        """)
                .param("userId", userId)
                .param("fingerprint", inputFingerprint)
                .param("after", timestamp(completedAfter))
                .query(rowMapper)
                .optional();
    }

    /** History, newest first (keyset on created_at, id). */
    List<ResumeAnalysis> page(UUID userId, Instant afterCreatedAt, UUID afterId, int limit) {
        String sql = "SELECT * FROM resume_analyses WHERE user_id = :userId"
                + (afterId != null ? " AND (created_at, id) < (:afterCreatedAt, :afterId)" : "")
                + " ORDER BY created_at DESC, id DESC LIMIT :limit";
        JdbcClient.StatementSpec statement = jdbc.sql(sql).param("userId", userId).param("limit", limit);
        if (afterId != null) {
            statement = statement.param("afterCreatedAt", timestamp(afterCreatedAt)).param("afterId", afterId);
        }
        return statement.query(rowMapper).list();
    }

    boolean delete(UUID id, UUID userId) {
        return jdbc.sql("DELETE FROM resume_analyses WHERE id = :id AND user_id = :userId")
                .param("id", id)
                .param("userId", userId)
                .update() == 1;
    }

    // ---------------------------------------------------------------- queue

    /**
     * Claims up to {@code limit} jobs: pending ones, and ones whose worker vanished (lease expired) with
     * attempts left. {@code FOR UPDATE SKIP LOCKED}: several instances can poll at the same time, each
     * gets different rows, and nobody waits for anybody's lock.
     */
    List<ResumeAnalysis> claim(int limit, int maxAttempts, Instant now, Instant leaseUntil) {
        return jdbc.sql("""
                        UPDATE resume_analyses
                        SET status = 'PROCESSING', attempts = attempts + 1, lease_until = :leaseUntil, updated_at = :now
                        WHERE id IN (
                            SELECT id FROM resume_analyses
                            WHERE attempts < :maxAttempts
                              AND ((status = 'PENDING' AND (lease_until IS NULL OR lease_until <= :now))
                                   OR (status = 'PROCESSING' AND lease_until < :now))
                            ORDER BY created_at
                            LIMIT :limit
                            FOR UPDATE SKIP LOCKED)
                        RETURNING *
                        """)
                .param("limit", limit)
                .param("maxAttempts", maxAttempts)
                .param("now", timestamp(now))
                .param("leaseUntil", timestamp(leaseUntil))
                .query(rowMapper)
                .list();
    }

    /**
     * Jobs whose worker vanished on their last attempt: nobody will ever finish them.
     *
     * @return the abandoned jobs, now FAILED (so their quota can be refunded)
     */
    List<ResumeAnalysis> failAbandoned(int maxAttempts, Instant now) {
        return jdbc.sql("""
                        UPDATE resume_analyses
                        SET status = 'FAILED', error_code = 'ABANDONED', lease_until = NULL, updated_at = :now
                        WHERE status = 'PROCESSING' AND lease_until < :now AND attempts >= :maxAttempts
                        RETURNING *
                        """)
                .param("maxAttempts", maxAttempts)
                .param("now", timestamp(now))
                .query(rowMapper)
                .list();
    }

    /**
     * Saves the result, but only if this worker still owns the job (fencing): same attempt, still
     * PROCESSING. If the lease expired and a newer attempt took over, the late result is dropped.
     */
    boolean complete(UUID id, int attempt, ResumeReport report, List<Citation> citedPosts, String model,
                     Integer promptTokens, Integer completionTokens, Instant now) {
        return jdbc.sql("""
                        UPDATE resume_analyses
                        SET status = 'COMPLETED', report = CAST(:report AS jsonb), cited_posts = CAST(:cited AS jsonb),
                            model = :model, prompt_tokens = :promptTokens, completion_tokens = :completionTokens,
                            error_code = NULL, lease_until = NULL, updated_at = :now, completed_at = :now
                        WHERE id = :id AND attempts = :attempt AND status = 'PROCESSING'
                        """)
                .param("id", id)
                .param("attempt", attempt)
                .param("report", jsonMapper.writeValueAsString(report))
                .param("cited", jsonMapper.writeValueAsString(citedPosts))
                .param("model", model)
                .param("promptTokens", promptTokens)
                .param("completionTokens", completionTokens)
                .param("now", timestamp(now))
                .update() == 1;
    }

    /**
     * Back to the queue for another attempt, not before {@code notBefore} (a rate-limited Gemini needs a
     * pause, not an instant retry). For a PENDING row lease_until means "not before". Same fencing rule.
     */
    boolean retryLater(UUID id, int attempt, ResumeAnalysis.ErrorCode lastError, Instant now, Instant notBefore) {
        return jdbc.sql("""
                        UPDATE resume_analyses
                        SET status = 'PENDING', error_code = :error, lease_until = :notBefore, updated_at = :now
                        WHERE id = :id AND attempts = :attempt AND status = 'PROCESSING'
                        """)
                .param("id", id)
                .param("attempt", attempt)
                .param("error", lastError.name())
                .param("now", timestamp(now))
                .param("notBefore", timestamp(notBefore))
                .update() == 1;
    }

    /** No attempts left (same fencing rule). */
    boolean fail(UUID id, int attempt, ResumeAnalysis.ErrorCode error, Instant now) {
        return jdbc.sql("""
                        UPDATE resume_analyses
                        SET status = 'FAILED', error_code = :error, lease_until = NULL, updated_at = :now
                        WHERE id = :id AND attempts = :attempt AND status = 'PROCESSING'
                        """)
                .param("id", id)
                .param("attempt", attempt)
                .param("error", error.name())
                .param("now", timestamp(now))
                .update() == 1;
    }

    private static OffsetDateTime timestamp(Instant instant) {
        return OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
    }

    private static Instant instant(OffsetDateTime value) {
        return value == null ? null : value.toInstant();
    }
}
