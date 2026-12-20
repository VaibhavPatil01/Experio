package com.experio.ai.vector;

import io.qdrant.client.PointIdFactory;
import io.qdrant.client.QdrantClient;
import io.qdrant.client.QueryFactory;
import io.qdrant.client.WithPayloadSelectorFactory;
import io.qdrant.client.WithVectorsSelectorFactory;
import io.qdrant.client.grpc.Collections.PayloadSchemaType;
import io.qdrant.client.grpc.Common.Filter;
import io.qdrant.client.grpc.JsonWithInt.Value;
import io.qdrant.client.grpc.Points.QueryPoints;
import io.qdrant.client.grpc.Points.RetrievedPoint;
import io.qdrant.client.grpc.Points.ScoredPoint;
import io.qdrant.client.grpc.Points.VectorOutput;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.qdrant.QdrantVectorStore;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * One Qdrant collection in which every point mirrors one entity of another service (a post, a user),
 * with point id = entity id.
 * <p>
 * Writes go through Spring AI's {@link VectorStore} (it calls the embedding model and upserts the
 * point). Reads that VectorStore cannot express (get by id, search by an existing vector, filters by
 * point id) use the native Qdrant client.
 * <p>
 * <b>Idempotent and cheap on repeats.</b> Kafka delivers at least once, and many changes don't touch
 * anything that is embedded. Each point stores a fingerprint of its text and metadata; an upsert with
 * the same fingerprint skips the embedding call. Each point also stores the entity's version, and an
 * older version never overwrites a newer one.
 */
public class VectorIndex {

    private static final Logger log = LoggerFactory.getLogger(VectorIndex.class);

    public static final String FINGERPRINT = "fingerprint";
    public static final String VERSION = "version";
    /** Where Spring AI's Qdrant store keeps the embedded text of a point. */
    public static final String TEXT = QdrantVectorStore.DEFAULT_CONTENT_FIELD_NAME;

    private static final Duration TIMEOUT = Duration.ofSeconds(10);

    private final String collection;
    private final VectorStore store;
    private final QdrantClient qdrant;
    private final int documentFormat;

    /**
     * @param documentFormat bump it when the way documents are built changes: every fingerprint then
     *                       differs, so each entity is re-embedded the next time an event for it arrives
     */
    public VectorIndex(String collection, VectorStore store, QdrantClient qdrant, int documentFormat) {
        this.collection = collection;
        this.store = store;
        this.qdrant = qdrant;
        this.documentFormat = documentFormat;
    }

    public enum Outcome { INDEXED, UNCHANGED, STALE }

    /**
     * @param metadata stored next to the vector (for filtering and for showing results); null values
     *                 are not allowed, leave the key out instead
     */
    public Outcome upsert(UUID id, long version, String text, Map<String, Object> metadata) {
        String fingerprint = fingerprint(text, metadata);

        Optional<Map<String, Value>> stored = payload(id, List.of(VERSION, FINGERPRINT));
        if (stored.isPresent()) {
            long storedVersion = stored.get().containsKey(VERSION) ? stored.get().get(VERSION).getIntegerValue() : -1;
            if (storedVersion > version) {
                // Kafka keeps one entity's events in order, so this is only a safety net (a manual replay)
                log.info("Ignoring version {} of {} in {}: version {} is already indexed",
                        version, id, collection, storedVersion);
                return Outcome.STALE;
            }
            Value storedFingerprint = stored.get().get(FINGERPRINT);
            if (storedFingerprint != null && fingerprint.equals(storedFingerprint.getStringValue())) {
                return Outcome.UNCHANGED;
            }
        }

        Map<String, Object> payload = new LinkedHashMap<>(metadata);
        payload.put(VERSION, Math.toIntExact(version)); // an Integer: Spring AI would store a Long as text
        payload.put(FINGERPRINT, fingerprint);
        store.add(List.of(new Document(id.toString(), text, payload)));
        return Outcome.INDEXED;
    }

    /** Deleting a point that does not exist is a no-op, so a redelivered delete is harmless. */
    public void delete(UUID id) {
        store.delete(List.of(id.toString()));
    }

    /**
     * Removes one payload field from every point the filter matches; vectors and other fields stay.
     * Removing a field that is already gone is a no-op, so a redelivered event is harmless.
     * <p>
     * The stored fingerprint still covers the old field, so the next upsert of such a point is not
     * skipped as "unchanged": it re-embeds and writes the payload as the new event describes it.
     */
    public void deletePayloadField(String field, Filter filter) {
        await(qdrant.deletePayloadAsync(collection, List.of(field), filter, true, null, null));
    }

    /** The stored vector of an entity, if it is indexed. Lets a search start from it without re-embedding. */
    public Optional<List<Float>> vectorOf(UUID id) {
        List<RetrievedPoint> points = await(qdrant.retrieveAsync(collection, List.of(PointIdFactory.id(id)),
                WithPayloadSelectorFactory.enable(false), WithVectorsSelectorFactory.enable(true), null));
        return points.stream().findFirst().map(point -> dense(point.getVectors().getVector()));
    }

    /** The text that was embedded for an entity, if it is indexed. */
    public Optional<String> textOf(UUID id) {
        return payload(id, List.of(TEXT))
                .map(payload -> payload.get(TEXT))
                .filter(Value::hasStringValue)
                .map(Value::getStringValue);
    }

    /** The closest points to {@code vector}, best first, with their payload (including {@link #TEXT}). */
    public List<ScoredPoint> nearest(List<Float> vector, Filter filter, int limit, float minScore) {
        return await(qdrant.queryAsync(QueryPoints.newBuilder()
                .setCollectionName(collection)
                .setQuery(QueryFactory.nearest(vector))
                .setFilter(filter)
                .setLimit(limit)
                .setScoreThreshold(minScore)
                .setWithPayload(WithPayloadSelectorFactory.enable(true))
                .build()));
    }

    /**
     * A payload index makes filtering on this field fast (without it Qdrant still filters correctly,
     * but by checking every candidate). Creating an index that already exists is a no-op.
     */
    public void ensureKeywordIndex(String field) {
        await(qdrant.createPayloadIndexAsync(collection, field, PayloadSchemaType.Keyword, null, true, null, null));
    }

    public String collection() {
        return collection;
    }

    private Optional<Map<String, Value>> payload(UUID id, List<String> fields) {
        List<RetrievedPoint> points = await(qdrant.retrieveAsync(collection, List.of(PointIdFactory.id(id)),
                WithPayloadSelectorFactory.include(fields), WithVectorsSelectorFactory.enable(false), null));
        return points.stream().findFirst().map(RetrievedPoint::getPayloadMap);
    }

    @SuppressWarnings("deprecation") // older servers fill the flat "data" field instead of "dense"
    private static List<Float> dense(VectorOutput vector) {
        return vector.hasDense() ? vector.getDense().getDataList() : vector.getDataList();
    }

    /** SHA-256 over everything that ends up in the point except the version (which changes on every edit). */
    private String fingerprint(String text, Map<String, Object> metadata) {
        String canonical = documentFormat + "\n" + new TreeMap<>(metadata) + "\n" + text;
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(canonical.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is required by every Java runtime", e);
        }
    }

    /** Failures surface as exceptions: a Kafka listener then retries, a request gets a 5xx. */
    private <T> T await(Future<T> future) {
        try {
            return future.get(TIMEOUT.toMillis(), TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new VectorStoreUnavailableException("Interrupted while calling Qdrant (" + collection + ")", e);
        } catch (ExecutionException | TimeoutException e) {
            future.cancel(true);
            throw new VectorStoreUnavailableException("Qdrant call failed (" + collection + ")", e);
        }
    }
}
