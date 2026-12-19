package com.experio.ai.posts;

import io.qdrant.client.PointIdFactory;
import io.qdrant.client.QdrantClient;
import io.qdrant.client.WithPayloadSelectorFactory;
import io.qdrant.client.WithVectorsSelectorFactory;
import io.qdrant.client.grpc.JsonWithInt.Value;
import io.qdrant.client.grpc.Points.RetrievedPoint;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * The searchable copy of every post: one Qdrant point per post, id = post id.
 * <p>
 * Writes go through Spring AI's {@link VectorStore} (it embeds the text and upserts the point); only
 * the "what is stored right now?" lookup uses the native Qdrant client, because VectorStore has no
 * get-by-id.
 * <p>
 * <b>Idempotent and cheap on repeats.</b> Kafka delivers at least once, and many edits don't change
 * anything that is indexed (fixing the salary, say). Each point stores a fingerprint of its text and
 * metadata; when an event would produce the same fingerprint, the Gemini call is skipped. Upserting by
 * post id means a redelivered event can never create a duplicate either.
 * <p>
 * <b>Privacy.</b> {@code authorId} is stored even for anonymous posts, because recommendations must
 * be able to leave out the reader's own posts. It is for filtering only and must never be returned
 * by an API; {@code anonymous} says when it is secret.
 */
@Component
class PostIndex {

    private static final Logger log = LoggerFactory.getLogger(PostIndex.class);

    static final String FINGERPRINT = "fingerprint";
    static final String VERSION = "version";

    /**
     * Bump when {@link PostDocumentBuilder} or the metadata layout changes: every fingerprint then
     * differs, so each post is re-embedded the next time an event for it arrives.
     */
    private static final int DOCUMENT_FORMAT = 1;

    private static final long QDRANT_TIMEOUT_SECONDS = 10;

    private final VectorStore vectorStore;
    private final QdrantClient qdrant;
    private final String collection;

    PostIndex(VectorStore vectorStore, QdrantClient qdrant,
              // Fully qualified: "Value" is also Qdrant's payload value type, imported above
              @org.springframework.beans.factory.annotation.Value("${spring.ai.vectorstore.qdrant.collection-name}")
              String collection) {
        this.vectorStore = vectorStore;
        this.qdrant = qdrant;
        this.collection = collection;
    }

    enum Outcome { INDEXED, UNCHANGED, STALE }

    Outcome upsert(PostSnapshot post) {
        String text = PostDocumentBuilder.build(post);
        Map<String, Object> metadata = metadata(post);
        String fingerprint = fingerprint(text, metadata);

        Optional<StoredPoint> stored = find(post.postId());
        if (stored.isPresent()) {
            if (stored.get().version() > post.version()) {
                // Kafka keeps one post's events in order, so this is only a safety net (a manual replay)
                log.info("Ignoring version {} of post {}: version {} is already indexed",
                        post.version(), post.postId(), stored.get().version());
                return Outcome.STALE;
            }
            if (fingerprint.equals(stored.get().fingerprint())) {
                return Outcome.UNCHANGED;
            }
        }

        metadata.put(VERSION, Math.toIntExact(post.version()));
        metadata.put(FINGERPRINT, fingerprint);
        vectorStore.add(List.of(new Document(post.postId().toString(), text, metadata)));
        return Outcome.INDEXED;
    }

    /** Deleting a point that does not exist is a no-op, so a redelivered delete is harmless. */
    void delete(UUID postId) {
        vectorStore.delete(List.of(postId.toString()));
    }

    /**
     * Payload stored next to the vector. Used to filter searches (company, technologies, ...) and to
     * show results without asking core-service. Null values are left out: Qdrant payloads (and Spring
     * AI documents) cannot hold them.
     */
    private static Map<String, Object> metadata(PostSnapshot post) {
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("postId", post.postId().toString());
        if (post.authorId() != null) {
            metadata.put("authorId", post.authorId().toString());
        }
        metadata.put("anonymous", post.anonymous());
        metadata.put("title", post.title());
        metadata.put("company", post.company());
        putIfPresent(metadata, "role", post.role());
        putIfPresent(metadata, "postType", post.postType());
        putIfPresent(metadata, "interviewResult", post.interviewResult());
        metadata.put("technologies", post.technologies());
        // RFC 3339 text: Qdrant can index it as a datetime and filter by range ("posts from the last year")
        metadata.put("createdAt", post.createdAt().toString());
        return metadata;
    }

    private static void putIfPresent(Map<String, Object> metadata, String key, String value) {
        if (value != null && !value.isBlank()) {
            metadata.put(key, value);
        }
    }

    /** SHA-256 over everything that ends up in the point except the version (which changes on every edit). */
    private static String fingerprint(String text, Map<String, Object> metadata) {
        String canonical = DOCUMENT_FORMAT + "\n" + new TreeMap<>(metadata) + "\n" + text;
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(canonical.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is required by every Java runtime", e);
        }
    }

    private Optional<StoredPoint> find(UUID postId) {
        try {
            List<RetrievedPoint> points = qdrant.retrieveAsync(collection, List.of(PointIdFactory.id(postId)),
                            WithPayloadSelectorFactory.include(List.of(FINGERPRINT, VERSION)),
                            WithVectorsSelectorFactory.enable(false), null)
                    .get(QDRANT_TIMEOUT_SECONDS, TimeUnit.SECONDS);
            return points.stream().findFirst().map(point -> {
                Map<String, Value> payload = point.getPayloadMap();
                Value version = payload.get(VERSION);
                Value fingerprint = payload.get(FINGERPRINT);
                return new StoredPoint(
                        version == null ? -1 : version.getIntegerValue(),
                        fingerprint == null ? "" : fingerprint.getStringValue());
            });
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while reading post " + postId + " from Qdrant", e);
        } catch (ExecutionException | TimeoutException e) {
            // Retried by the Kafka error handler
            throw new IllegalStateException("Could not read post " + postId + " from Qdrant", e);
        }
    }

    private record StoredPoint(long version, String fingerprint) {
    }
}
