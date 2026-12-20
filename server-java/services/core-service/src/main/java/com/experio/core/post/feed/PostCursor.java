package com.experio.core.post.feed;

import com.experio.core.common.pagination.InvalidCursorException;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.UUID;

/**
 * Position in the feed: the sort values of the last item on the previous page.
 * <p>
 * Sent to clients as an opaque URL-safe token, so the format can change without breaking them.
 * The sort order is embedded so a "new" cursor cannot be replayed against the "top" feed.
 */
record PostCursor(PostSort sort, int score, Instant createdAt, UUID id) {

    private static final String SEPARATOR = "|";

    static PostCursor after(PostSort sort, PostFeedRow lastRow) {
        return new PostCursor(sort, lastRow.score(), lastRow.createdAt(), lastRow.id());
    }

    String encode() {
        String raw = String.join(SEPARATOR, sort.name(), Integer.toString(score), createdAt.toString(), id.toString());
        return Base64.getUrlEncoder().withoutPadding().encodeToString(raw.getBytes(StandardCharsets.UTF_8));
    }

    static PostCursor decode(String token, PostSort expectedSort) {
        try {
            String raw = new String(Base64.getUrlDecoder().decode(token), StandardCharsets.UTF_8);
            String[] parts = raw.split("\\|");
            if (parts.length != 4) {
                throw new InvalidCursorException("Cursor has " + parts.length + " parts");
            }
            PostCursor cursor = new PostCursor(PostSort.valueOf(parts[0]), Integer.parseInt(parts[1]),
                    Instant.parse(parts[2]), UUID.fromString(parts[3]));
            if (cursor.sort() != expectedSort) {
                throw new InvalidCursorException("Cursor for " + cursor.sort() + " used with sort " + expectedSort);
            }
            return cursor;
        } catch (InvalidCursorException e) {
            throw e;
        } catch (RuntimeException e) {
            throw new InvalidCursorException("Malformed cursor: " + e.getMessage());
        }
    }
}
