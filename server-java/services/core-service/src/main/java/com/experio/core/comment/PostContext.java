package com.experio.core.comment;

import java.util.UUID;

/**
 * The bits of the post that decide how its comments are shown: on an anonymous post, the post
 * author's own comments must stay anonymous too, otherwise replying would reveal who wrote it.
 */
record PostContext(UUID postId, UUID postAuthorId, boolean anonymousPost) {

    boolean hidesIdentityOf(UUID userId) {
        return anonymousPost && userId != null && userId.equals(postAuthorId);
    }
}
