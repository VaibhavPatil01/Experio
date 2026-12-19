package com.experio.core.comment;

import com.experio.core.common.pagination.InvalidCursorException;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.UUID;

/** Keyset position (created_at, id) of the last comment on the previous page, as an opaque token. */
record CommentCursor(Instant createdAt, UUID id) {

    static CommentCursor after(CommentRow row) {
        return new CommentCursor(row.createdAt(), row.id());
    }

    String encode() {
        String raw = createdAt + "|" + id;
        return Base64.getUrlEncoder().withoutPadding().encodeToString(raw.getBytes(StandardCharsets.UTF_8));
    }

    static CommentCursor decodeOrNull(String token) {
        if (token == null || token.isBlank()) {
            return null;
        }
        try {
            String[] parts = new String(Base64.getUrlDecoder().decode(token.trim()), StandardCharsets.UTF_8).split("\\|");
            if (parts.length != 2) {
                throw new InvalidCursorException("Comment cursor has " + parts.length + " parts");
            }
            return new CommentCursor(Instant.parse(parts[0]), UUID.fromString(parts[1]));
        } catch (InvalidCursorException e) {
            throw e;
        } catch (RuntimeException e) {
            throw new InvalidCursorException("Malformed comment cursor: " + e.getMessage());
        }
    }
}
