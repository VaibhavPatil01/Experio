package com.experio.notification.events;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.List;
import java.util.UUID;

/**
 * This service's OWN copy of ai-service's {@code post.matched.v1} contract (same reasoning as
 * {@link CommentAddedPayload}: services share the JSON contract, never a jar). Tolerant reader:
 * unknown fields are ignored.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
record PostMatchedPayload(UUID postId, List<Match> matches) {

    static final String TYPE = "post.matched.v1";

    /** ai-service sends at most 1000; anything far beyond is a bug upstream, not a batch to store. */
    static final int MAX_MATCHES = 1_000;

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Match(UUID userId, Integer matchPercent) {
    }

    PostMatchedPayload validated() {
        if (postId == null || matches == null) {
            throw new InvalidEventException("post.matched.v1 needs postId and matches");
        }
        if (matches.size() > MAX_MATCHES) {
            throw new InvalidEventException("post.matched.v1 with " + matches.size() + " matches (max " + MAX_MATCHES + ")");
        }
        return this;
    }
}
