package com.experio.ai.chat;

import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static com.experio.ai.chat.SqlTimes.instant;
import static com.experio.ai.chat.SqlTimes.timestamp;

/**
 * Messages are only reached through a session that was already checked to belong to the caller, so
 * the queries here filter by session, not by user.
 */
@Repository
class ChatMessageRepository {

    private static final TypeReference<List<Citation>> CITATIONS = new TypeReference<>() {
    };

    private final JdbcClient jdbc;
    private final JsonMapper jsonMapper;
    private final RowMapper<ChatMessage> rowMapper;

    ChatMessageRepository(JdbcClient jdbc, JsonMapper jsonMapper) {
        this.jdbc = jdbc;
        this.jsonMapper = jsonMapper;
        this.rowMapper = (rs, rowNum) -> new ChatMessage(
                rs.getObject("id", UUID.class),
                rs.getObject("session_id", UUID.class),
                rs.getLong("seq"),
                ChatMessage.Role.valueOf(rs.getString("role")),
                rs.getString("content"),
                ChatMessage.Status.valueOf(rs.getString("status")),
                jsonMapper.readValue(rs.getString("citations"), CITATIONS),
                rs.getString("model"),
                rs.getObject("prompt_tokens", Integer.class),
                rs.getObject("completion_tokens", Integer.class),
                rs.getString("feedback") == null ? null : ChatMessage.Feedback.valueOf(rs.getString("feedback")),
                instant(rs.getObject("created_at", OffsetDateTime.class)));
    }

    /** @return the message with the seq the database assigned */
    ChatMessage insert(ChatMessage message) {
        long seq = jdbc.sql("""
                        INSERT INTO chat_messages (id, session_id, role, content, status, citations, model,
                                                   prompt_tokens, completion_tokens, created_at)
                        VALUES (:id, :sessionId, :role, :content, :status, CAST(:citations AS jsonb), :model,
                                :promptTokens, :completionTokens, :createdAt)
                        RETURNING seq
                        """)
                .param("id", message.id())
                .param("sessionId", message.sessionId())
                .param("role", message.role().name())
                .param("content", message.content())
                .param("status", message.status().name())
                .param("citations", jsonMapper.writeValueAsString(message.citations()))
                .param("model", message.model())
                .param("promptTokens", message.promptTokens())
                .param("completionTokens", message.completionTokens())
                .param("createdAt", timestamp(message.createdAt()))
                .query(Long.class)
                .single();
        return message.withSeq(seq);
    }

    /**
     * One page of a conversation for the UI, going back in time: the newest {@code limit} messages
     * before {@code beforeSeq} (or the newest of all), returned oldest first, ready to display.
     */
    List<ChatMessage> pageBefore(UUID sessionId, Long beforeSeq, int limit) {
        String sql = "SELECT * FROM chat_messages WHERE session_id = :sessionId"
                + (beforeSeq != null ? " AND seq < :beforeSeq" : "")
                + " ORDER BY seq DESC LIMIT :limit";
        JdbcClient.StatementSpec statement = jdbc.sql(sql)
                .param("sessionId", sessionId)
                .param("limit", limit);
        if (beforeSeq != null) {
            statement = statement.param("beforeSeq", beforeSeq);
        }
        return oldestFirst(statement.query(rowMapper).list());
    }

    /**
     * Short-term memory for the prompt: the latest {@code limit} messages after the summary boundary
     * and before the current question, oldest first.
     */
    List<ChatMessage> recent(UUID sessionId, long afterSeq, long beforeSeq, int limit) {
        return oldestFirst(jdbc.sql("""
                        SELECT * FROM chat_messages
                        WHERE session_id = :sessionId AND seq > :afterSeq AND seq < :beforeSeq
                        ORDER BY seq DESC LIMIT :limit
                        """)
                .param("sessionId", sessionId)
                .param("afterSeq", afterSeq)
                .param("beforeSeq", beforeSeq)
                .param("limit", limit)
                .query(rowMapper)
                .list());
    }

    /** The newest message of the conversation (the only one that can be regenerated). */
    Optional<ChatMessage> latest(UUID sessionId) {
        return jdbc.sql("SELECT * FROM chat_messages WHERE session_id = :sessionId ORDER BY seq DESC LIMIT 1")
                .param("sessionId", sessionId)
                .query(rowMapper)
                .optional();
    }

    /** The newest question before {@code beforeSeq}: what an answer at that position replied to. */
    Optional<ChatMessage> questionBefore(UUID sessionId, long beforeSeq) {
        return jdbc.sql("""
                        SELECT * FROM chat_messages
                        WHERE session_id = :sessionId AND seq < :beforeSeq AND role = 'USER'
                        ORDER BY seq DESC LIMIT 1
                        """)
                .param("sessionId", sessionId)
                .param("beforeSeq", beforeSeq)
                .query(rowMapper)
                .optional();
    }

    boolean delete(UUID sessionId, UUID messageId) {
        return jdbc.sql("DELETE FROM chat_messages WHERE session_id = :sessionId AND id = :id")
                .param("sessionId", sessionId)
                .param("id", messageId)
                .update() == 1;
    }

    /** Everything the summary does not cover yet, oldest first. */
    List<ChatMessage> after(UUID sessionId, long afterSeq) {
        return jdbc.sql("SELECT * FROM chat_messages WHERE session_id = :sessionId AND seq > :afterSeq ORDER BY seq")
                .param("sessionId", sessionId)
                .param("afterSeq", afterSeq)
                .query(rowMapper)
                .list();
    }

    long countAfter(UUID sessionId, long afterSeq) {
        return jdbc.sql("SELECT count(*) FROM chat_messages WHERE session_id = :sessionId AND seq > :afterSeq")
                .param("sessionId", sessionId)
                .param("afterSeq", afterSeq)
                .query(Long.class)
                .single();
    }

    /**
     * Rates an answer (null clears the rating).
     *
     * @return false when the session has no such answer
     */
    boolean setFeedback(UUID sessionId, UUID messageId, ChatMessage.Feedback feedback) {
        return jdbc.sql("""
                        UPDATE chat_messages SET feedback = :feedback
                        WHERE id = :id AND session_id = :sessionId AND role = 'ASSISTANT'
                        """)
                .param("id", messageId)
                .param("sessionId", sessionId)
                .param("feedback", feedback == null ? null : feedback.name())
                .update() == 1;
    }

    private static List<ChatMessage> oldestFirst(List<ChatMessage> newestFirst) {
        List<ChatMessage> messages = new ArrayList<>(newestFirst);
        Collections.reverse(messages);
        return messages;
    }
}
