package com.experio.core.outbox;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Types;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

/**
 * Plain JDBC: the outbox is a queue, not a domain model, and the claim query needs
 * {@code FOR UPDATE SKIP LOCKED}, which JPQL cannot express.
 * <p>
 * The JDBC calls join the surrounding JPA transaction: both use the same DataSource, and Spring's
 * transaction manager hands them the same connection.
 */
@Repository
class OutboxRepository {

    /** A claimed row: its sequence id, how often it failed so far, and the message to send. */
    record PendingEvent(long id, int attempts, OutboxMessage message) {
    }

    private static final String CLAIM = """
            SELECT o.id, o.event_id, o.event_type, o.aggregate_type, o.aggregate_id,
                   o.occurred_at, o.payload::text AS payload, o.trace_parent, o.attempts
            FROM outbox_events o
            WHERE o.published_at IS NULL AND o.dead_at IS NULL
              AND o.next_attempt_at <= :now
              -- per-aggregate ordering: wait while an OLDER event of the same aggregate is still pending
              -- (e.g. backing off after a failure, or locked by another relay right now)
              AND NOT EXISTS (
                  SELECT 1 FROM outbox_events older
                  WHERE older.aggregate_type = o.aggregate_type
                    AND older.aggregate_id = o.aggregate_id
                    AND older.id < o.id
                    AND older.published_at IS NULL AND older.dead_at IS NULL)
            ORDER BY o.id
            LIMIT :limit
            -- lock the claimed rows; rows already locked by another relay instance are skipped, not
            -- waited for, so several instances share the work without ever sending one row twice
            FOR UPDATE OF o SKIP LOCKED
            """;

    private final NamedParameterJdbcTemplate jdbc;

    OutboxRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    void append(OutboxMessage message) {
        jdbc.update("""
                        INSERT INTO outbox_events (event_id, event_type, aggregate_type, aggregate_id, payload, occurred_at,
                                                   next_attempt_at, trace_parent)
                        VALUES (:eventId, :eventType, :aggregateType, :aggregateId, CAST(:payload AS jsonb), :occurredAt,
                                :occurredAt, :traceParent)
                        """,
                new MapSqlParameterSource()
                        .addValue("eventId", message.eventId())
                        .addValue("eventType", message.eventType())
                        .addValue("aggregateType", message.aggregateType())
                        .addValue("aggregateId", message.aggregateId())
                        .addValue("payload", message.payload())
                        .addValue("occurredAt", timestamp(message.occurredAt()))
                        .addValue("traceParent", message.traceParent(), Types.VARCHAR));
    }

    /** Must run inside a transaction: the row locks live until it ends. */
    List<PendingEvent> claimBatch(int limit, Instant now) {
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("now", timestamp(now))
                .addValue("limit", limit);
        return jdbc.query(CLAIM, params, (rs, rowNum) -> new PendingEvent(
                rs.getLong("id"),
                rs.getInt("attempts"),
                new OutboxMessage(
                        rs.getObject("event_id", UUID.class),
                        rs.getString("event_type"),
                        rs.getString("aggregate_type"),
                        rs.getObject("aggregate_id", UUID.class),
                        rs.getObject("occurred_at", OffsetDateTime.class).toInstant(),
                        rs.getString("payload"),
                        rs.getString("trace_parent"))));
    }

    void markPublished(long id, Instant now) {
        jdbc.update("UPDATE outbox_events SET published_at = :now, attempts = attempts + 1, last_error = NULL WHERE id = :id",
                new MapSqlParameterSource("id", id).addValue("now", timestamp(now)));
    }

    void markFailed(long id, int attempts, Instant nextAttemptAt, String error) {
        jdbc.update("""
                        UPDATE outbox_events SET attempts = :attempts, next_attempt_at = :next, last_error = :error
                        WHERE id = :id
                        """,
                new MapSqlParameterSource("id", id)
                        .addValue("attempts", attempts)
                        .addValue("next", timestamp(nextAttemptAt))
                        .addValue("error", error));
    }

    void markDead(long id, int attempts, Instant now, String error) {
        jdbc.update("UPDATE outbox_events SET attempts = :attempts, dead_at = :now, last_error = :error WHERE id = :id",
                new MapSqlParameterSource("id", id)
                        .addValue("attempts", attempts)
                        .addValue("now", timestamp(now))
                        .addValue("error", error));
    }

    int deletePublishedBefore(Instant cutoff) {
        return jdbc.update("DELETE FROM outbox_events WHERE published_at < :cutoff",
                new MapSqlParameterSource("cutoff", timestamp(cutoff)));
    }

    private static OffsetDateTime timestamp(Instant instant) {
        return OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
    }
}
