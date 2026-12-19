package com.experio.ai.chat;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * One message of a conversation: the user's question or the assistant's answer.
 *
 * @param seq       strict order within the database (assigned on insert; 0 before)
 * @param citations the posts an answer cites (always empty for questions)
 * @param model     the model that wrote an answer (null for questions)
 */
record ChatMessage(
        UUID id,
        UUID sessionId,
        long seq,
        Role role,
        String content,
        Status status,
        List<Citation> citations,
        String model,
        Integer promptTokens,
        Integer completionTokens,
        Feedback feedback,
        Instant createdAt
) {

    enum Role { USER, ASSISTANT }

    /** How an answer ended. Questions are always COMPLETED. */
    enum Status {
        COMPLETED,
        /** The reader disconnected (closed the tab, pressed "stop"): the part written so far is kept. */
        STOPPED,
        /** Gemini failed in the middle of the answer: the part written so far is kept. */
        FAILED
    }

    enum Feedback { LIKE, DISLIKE }

    static ChatMessage question(UUID sessionId, String content, Instant now) {
        return new ChatMessage(UUID.randomUUID(), sessionId, 0, Role.USER, content, Status.COMPLETED,
                List.of(), null, null, null, null, now);
    }

    static ChatMessage answer(UUID sessionId, String content, Status status, List<Citation> citations,
                              String model, Integer promptTokens, Integer completionTokens, Instant now) {
        return new ChatMessage(UUID.randomUUID(), sessionId, 0, Role.ASSISTANT, content, status,
                List.copyOf(citations), model, promptTokens, completionTokens, null, now);
    }

    ChatMessage withSeq(long seq) {
        return new ChatMessage(id, sessionId, seq, role, content, status, citations, model,
                promptTokens, completionTokens, feedback, createdAt);
    }
}
