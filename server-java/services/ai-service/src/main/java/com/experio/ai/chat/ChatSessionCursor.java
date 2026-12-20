package com.experio.ai.chat;

import com.experio.ai.web.Cursors;

import java.time.Instant;
import java.util.UUID;

/** Keyset position "after this session" in the chat list: opaque Base64 of {@code pinned|updatedAt|id}. */
record ChatSessionCursor(boolean pinned, Instant updatedAt, UUID id) {

    static ChatSessionCursor after(ChatSession session) {
        return new ChatSessionCursor(session.pinned(), session.updatedAt(), session.id());
    }

    String encode() {
        return Cursors.encode(pinned + "|" + updatedAt + "|" + id);
    }

    static ChatSessionCursor decodeOrNull(String cursor) {
        return Cursors.decode(cursor, 3, parts -> new ChatSessionCursor(
                Boolean.parseBoolean(parts[0]), Instant.parse(parts[1]), UUID.fromString(parts[2])));
    }
}
