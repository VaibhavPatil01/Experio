package com.experio.ai.chat;

import java.time.Instant;
import java.util.UUID;

/**
 * One conversation of one user.
 *
 * @param title             null until the first message names the conversation
 * @param summary           running summary of all messages up to {@code summarizedThrough}, or null
 * @param summarizedThrough seq of the last message the summary covers (0 = none)
 * @param updatedAt         time of the last message: the chat list is sorted by it
 */
record ChatSession(
        UUID id,
        UUID userId,
        String title,
        boolean pinned,
        String summary,
        long summarizedThrough,
        Instant createdAt,
        Instant updatedAt
) {
}
