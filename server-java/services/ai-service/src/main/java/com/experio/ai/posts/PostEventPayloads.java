package com.experio.ai.posts;

import com.experio.ai.events.InvalidEventException;

import java.util.UUID;

/** JSON bodies of the post events this service understands, by CloudEvents type ({@code ce_type}). */
final class PostEventPayloads {

    static final String PUBLISHED = "post.published.v1";
    static final String UPDATED = "post.updated.v1";
    static final String DELETED = "post.deleted.v1";

    private PostEventPayloads() {
    }

    /** Body of "published" and "updated": the complete current state of the post. */
    record PostChanged(PostSnapshot post) {
        PostSnapshot validated() {
            if (post == null) {
                throw new InvalidEventException("Post event without a post");
            }
            return post.validated();
        }
    }

    record PostDeleted(UUID postId) {
        UUID validated() {
            if (postId == null) {
                throw new InvalidEventException("Delete event without postId");
            }
            return postId;
        }
    }
}
