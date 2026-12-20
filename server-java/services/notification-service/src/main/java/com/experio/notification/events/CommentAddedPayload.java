package com.experio.notification.events;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.UUID;

/**
 * This service's OWN copy of the {@code comment.added.v1} contract. Services share the contract
 * (topic + JSON shape), not Java classes: a shared jar would force both to upgrade in lockstep.
 * <p>
 * "Tolerant reader": unknown fields are ignored (the producer may add fields at any time), and
 * {@code authorAnonymous} is a wrapper so events produced before that field existed still parse.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
record CommentAddedPayload(
        UUID commentId,
        UUID postId,
        UUID commentAuthorId,
        UUID postAuthorId,
        UUID parentAuthorId,
        UUID replyToUserId,
        Boolean authorAnonymous
) {

    static final String TYPE = "comment.added.v1";

    CommentAddedPayload validated() {
        if (commentId == null || postId == null || commentAuthorId == null) {
            throw new InvalidEventException("comment.added.v1 needs commentId, postId and commentAuthorId");
        }
        return this;
    }

    boolean isReply() {
        return parentAuthorId != null;
    }

    boolean isAnonymous() {
        return Boolean.TRUE.equals(authorAnonymous);
    }
}
