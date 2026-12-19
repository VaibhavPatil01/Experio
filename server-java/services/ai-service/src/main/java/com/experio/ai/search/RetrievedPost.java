package com.experio.ai.search;

import com.experio.ai.posts.PostPayload;
import com.experio.ai.vector.VectorIndex;
import io.qdrant.client.grpc.JsonWithInt.Value;
import io.qdrant.client.grpc.Points.ScoredPoint;

import java.util.Map;
import java.util.UUID;

/**
 * A post found for a chat question: the full indexed text (title, company, rounds, questions, tips,
 * the experience itself) plus what a citation needs. Like {@link PostMatch}, no author.
 *
 * @param text the document that was embedded for the post (see PostDocumentBuilder)
 */
public record RetrievedPost(UUID postId, String title, String company, String role, double similarity, String text) {

    static RetrievedPost from(ScoredPoint point) {
        Map<String, Value> payload = point.getPayloadMap();
        return new RetrievedPost(
                UUID.fromString(text(payload, PostPayload.POST_ID)),
                text(payload, PostPayload.TITLE),
                text(payload, PostPayload.COMPANY),
                text(payload, PostPayload.ROLE),
                point.getScore(),
                text(payload, VectorIndex.TEXT));
    }

    private static String text(Map<String, Value> payload, String key) {
        Value value = payload.get(key);
        return value == null || !value.hasStringValue() ? null : value.getStringValue();
    }
}
