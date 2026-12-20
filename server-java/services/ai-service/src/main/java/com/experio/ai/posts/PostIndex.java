package com.experio.ai.posts;

import com.experio.ai.privacy.DeletedUsers;
import com.experio.ai.vector.VectorIndex;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * The searchable copy of every post: one point per post in the posts collection.
 * <p>
 * <b>Privacy.</b> {@code authorId} is stored even for anonymous posts, because recommendations must
 * leave out the reader's own posts. It is for filtering only and is never returned by an API. Once
 * the author deletes their account it is no longer stored (see {@code AccountEraser}).
 */
@Component
class PostIndex {

    private final VectorIndex vectors;
    private final DeletedUsers deletedUsers;

    PostIndex(@Qualifier("postVectors") VectorIndex vectors, DeletedUsers deletedUsers) {
        this.vectors = vectors;
        this.deletedUsers = deletedUsers;
    }

    VectorIndex.Outcome upsert(PostSnapshot post) {
        // Post events and the account deletion travel on different topics, so an event written before
        // the deletion can be read after the erase: it must not bring the author id back.
        boolean authorKnown = post.authorId() != null && !deletedUsers.isDeleted(post.authorId());
        return vectors.upsert(post.postId(), post.version(), PostDocumentBuilder.build(post), metadata(post, authorKnown));
    }

    void delete(UUID postId) {
        vectors.delete(postId);
    }

    /**
     * Payload stored next to the vector: used to filter searches and to show results without asking
     * core-service. Null values are left out (Qdrant payloads and Spring AI documents cannot hold them).
     */
    private static Map<String, Object> metadata(PostSnapshot post, boolean authorKnown) {
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put(PostPayload.POST_ID, post.postId().toString());
        if (authorKnown) {
            metadata.put(PostPayload.AUTHOR_ID, post.authorId().toString());
        }
        metadata.put(PostPayload.ANONYMOUS, post.anonymous());
        metadata.put(PostPayload.TITLE, post.title());
        metadata.put(PostPayload.COMPANY, post.company());
        putIfPresent(metadata, PostPayload.ROLE, post.role());
        putIfPresent(metadata, PostPayload.POST_TYPE, post.postType());
        putIfPresent(metadata, PostPayload.INTERVIEW_RESULT, post.interviewResult());
        metadata.put(PostPayload.TECHNOLOGIES, post.technologies());
        // RFC 3339 text: Qdrant can index it as a datetime and filter by range ("posts from the last year")
        metadata.put(PostPayload.CREATED_AT, post.createdAt().toString());
        return metadata;
    }

    private static void putIfPresent(Map<String, Object> metadata, String key, String value) {
        if (value != null && !value.isBlank()) {
            metadata.put(key, value);
        }
    }
}
