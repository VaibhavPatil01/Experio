package com.experio.ai.matching;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

/**
 * The "post.matched.v1" contract, published on {@code experio.ai.events} with key = post id:
 * these users' profiles match this newly published post.
 * <p>
 * One event per post (not one per user): the consumer stores all notifications in one transaction,
 * and the batch is bounded by {@code max-recipients}. Ids only, as in core-service's events: names and
 * titles are looked up by whoever displays them, so they are never stale copies.
 */
public record PostMatchedEvent(UUID postId, List<Match> matches) {

    public static final String TYPE = "post.matched.v1";

    /** @param matchPercent 0 - 100, for the "82% match" badge */
    public record Match(UUID userId, int matchPercent) {
    }

    /**
     * The event id is derived from the post id, not random. Kafka delivers the post event at least once,
     * so the matching can run (and publish) twice for one post; with the same id both times, the
     * consumer's de-duplication recognises the second event as a repeat. A random id would notify
     * every matched user twice.
     */
    public static UUID eventIdFor(UUID postId) {
        return UUID.nameUUIDFromBytes((TYPE + ":" + postId).getBytes(StandardCharsets.UTF_8));
    }
}
