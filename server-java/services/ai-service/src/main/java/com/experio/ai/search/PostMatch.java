package com.experio.ai.search;

import com.experio.ai.posts.PostPayload;
import io.qdrant.client.grpc.JsonWithInt.Value;
import io.qdrant.client.grpc.Points.ScoredPoint;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * One search result: enough to render a card and link to the post. The frontend loads the full post
 * from core-service when it is opened.
 * <p>
 * Deliberately no author: the index stores the author id even for anonymous posts (for filtering),
 * and the safest way never to leak it is to never put it in a response.
 *
 * @param similarity   raw cosine similarity (0 - 1), for sorting and debugging
 * @param matchPercent the same, normalized for display (see {@link SearchProperties})
 */
public record PostMatch(
        UUID postId,
        String title,
        String company,
        String role,
        String postType,
        String interviewResult,
        List<String> technologies,
        Instant createdAt,
        double similarity,
        int matchPercent
) {

    static PostMatch from(ScoredPoint point, SearchProperties properties) {
        Map<String, Value> payload = point.getPayloadMap();
        return new PostMatch(
                UUID.fromString(text(payload, PostPayload.POST_ID)),
                text(payload, PostPayload.TITLE),
                text(payload, PostPayload.COMPANY),
                text(payload, PostPayload.ROLE),
                text(payload, PostPayload.POST_TYPE),
                text(payload, PostPayload.INTERVIEW_RESULT),
                payload.containsKey(PostPayload.TECHNOLOGIES)
                        ? payload.get(PostPayload.TECHNOLOGIES).getListValue().getValuesList().stream()
                                .map(Value::getStringValue).toList()
                        : List.of(),
                payload.containsKey(PostPayload.CREATED_AT) ? Instant.parse(text(payload, PostPayload.CREATED_AT)) : null,
                point.getScore(),
                properties.matchPercent(point.getScore()));
    }

    private static String text(Map<String, Value> payload, String key) {
        Value value = payload.get(key);
        return value == null || !value.hasStringValue() ? null : value.getStringValue();
    }
}
