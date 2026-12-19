package com.experio.ai.posts;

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
 * leave out the reader's own posts. It is for filtering only and is never returned by an API.
 */
@Component
class PostIndex {

    private final VectorIndex vectors;

    PostIndex(@Qualifier("postVectors") VectorIndex vectors) {
        this.vectors = vectors;
    }

    VectorIndex.Outcome upsert(PostSnapshot post) {
        return vectors.upsert(post.postId(), post.version(), PostDocumentBuilder.build(post), metadata(post));
    }

    void delete(UUID postId) {
        vectors.delete(postId);
    }

    /**
     * Payload stored next to the vector: used to filter searches and to show results without asking
     * core-service. Null values are left out (Qdrant payloads and Spring AI documents cannot hold them).
     */
    private static Map<String, Object> metadata(PostSnapshot post) {
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put(PostPayload.POST_ID, post.postId().toString());
        if (post.authorId() != null) {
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
