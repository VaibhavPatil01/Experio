package com.experio.ai.chat;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** A message as the UI shows it. Token counts and the model name stay internal (cost tracking). */
record ChatMessageResponse(
        UUID id,
        ChatMessage.Role role,
        String content,
        ChatMessage.Status status,
        List<Citation> citations,
        ChatMessage.Feedback feedback,
        Instant createdAt
) {

    static ChatMessageResponse from(ChatMessage message) {
        return new ChatMessageResponse(message.id(), message.role(), message.content(), message.status(),
                message.citations(), message.feedback(), message.createdAt());
    }
}
