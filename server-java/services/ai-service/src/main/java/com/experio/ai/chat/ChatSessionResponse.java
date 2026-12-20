package com.experio.ai.chat;

import java.time.Instant;
import java.util.UUID;

/** A conversation in the chat list. The summary is internal memory for the model, not shown. */
record ChatSessionResponse(UUID id, String title, boolean pinned, Instant createdAt, Instant updatedAt) {

    static ChatSessionResponse from(ChatSession session) {
        return new ChatSessionResponse(session.id(), session.title(), session.pinned(),
                session.createdAt(), session.updatedAt());
    }
}
