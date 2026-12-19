package com.experio.ai;

import org.springframework.ai.document.Document;
import org.springframework.ai.embedding.Embedding;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.embedding.EmbeddingRequest;
import org.springframework.ai.embedding.EmbeddingResponse;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.CRC32;

/**
 * Stands in for Gemini in tests: no network, no API key, no cost, same answer every run.
 * <p>
 * "Bag of words" hashing: each word adds 1 to one of {@value #DIMENSIONS} buckets, then the vector is
 * normalized. Texts sharing words get similar vectors, so similarity search returns sensible results,
 * which is all the tests need. It also records every text it embedded and can be told to fail, to
 * simulate Gemini answering "429 Too Many Requests".
 */
public class FakeEmbeddingModel implements EmbeddingModel {

    /** Many buckets, few collisions: unrelated texts score close to 0, related ones clearly above. */
    public static final int DIMENSIONS = 1024;

    /** Any text containing this word makes the call fail, without affecting other tests' calls. */
    public static final String FAILING_WORD = "simulatedoutage";

    private final List<String> embeddedTexts = new CopyOnWriteArrayList<>();
    private final AtomicInteger failuresToSimulate = new AtomicInteger();

    @Override
    public EmbeddingResponse call(EmbeddingRequest request) {
        if (failuresToSimulate.getAndUpdate(n -> Math.max(0, n - 1)) > 0
                || request.getInstructions().stream().anyMatch(text -> text.contains(FAILING_WORD))) {
            throw new IllegalStateException("Simulated Gemini failure: 429 Too Many Requests");
        }
        List<Embedding> embeddings = new ArrayList<>();
        List<String> texts = request.getInstructions();
        for (int i = 0; i < texts.size(); i++) {
            embeddedTexts.add(texts.get(i));
            embeddings.add(new Embedding(vectorOf(texts.get(i)), i));
        }
        return new EmbeddingResponse(embeddings);
    }

    @Override
    public float[] embed(Document document) {
        return embed(document.getText());
    }

    /** Known up front; the default implementation would embed a test string to find out. */
    @Override
    public int dimensions() {
        return DIMENSIONS;
    }

    /** How many embedded texts contained {@code marker}. */
    public long embeddingsContaining(String marker) {
        return embeddedTexts.stream().filter(text -> text.contains(marker)).count();
    }

    /** The next {@code count} calls throw, like a rate-limited API. */
    public void failNextCalls(int count) {
        failuresToSimulate.set(count);
    }

    private static float[] vectorOf(String text) {
        float[] vector = new float[DIMENSIONS];
        for (String word : text.toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{N}]+")) {
            if (!word.isEmpty()) {
                CRC32 crc = new CRC32();
                crc.update(word.getBytes(StandardCharsets.UTF_8));
                vector[(int) (crc.getValue() % DIMENSIONS)] += 1f;
            }
        }
        double norm = 0;
        for (float v : vector) {
            norm += v * v;
        }
        if (norm == 0) {
            vector[0] = 1f; // cosine distance is undefined for a zero vector
            return vector;
        }
        float length = (float) Math.sqrt(norm);
        for (int i = 0; i < vector.length; i++) {
            vector[i] /= length;
        }
        return vector;
    }
}
