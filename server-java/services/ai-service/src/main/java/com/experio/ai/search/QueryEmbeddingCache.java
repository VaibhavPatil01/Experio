package com.experio.ai.search;

import org.springframework.stereotype.Component;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;

/**
 * Remembers the embeddings of recent search queries (least recently used are evicted). People search
 * for the same things ("amazon sde interview") again and again; each hit saves a Gemini call and
 * about 300 ms. Same idea as the NodeCache in the Node app.
 * <p>
 * Per instance and in memory: fine for a cache (a miss only costs one call). One entry is a 3072-float
 * vector, about 12 KB, so 500 entries stay around 6 MB.
 */
@Component
class QueryEmbeddingCache {

    private final Map<String, List<Float>> entries;

    QueryEmbeddingCache(SearchProperties properties) {
        int capacity = properties.queryCacheSize();
        // accessOrder = true: get() moves an entry to the end, so the eldest is the least recently used
        this.entries = Collections.synchronizedMap(new LinkedHashMap<>(16, 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<String, List<Float>> eldest) {
                return size() > capacity;
            }
        });
    }

    /**
     * The embedding of {@code query}, computed by {@code embed} on a miss. Not computed under a lock:
     * two simultaneous misses for the same query may both call the model, which is harmless and keeps
     * one slow call from blocking every other search.
     */
    List<Float> get(String query, Function<String, List<Float>> embed) {
        String key = normalize(query);
        List<Float> cached = entries.get(key);
        if (cached != null) {
            return cached;
        }
        List<Float> computed = embed.apply(key);
        entries.put(key, computed);
        return computed;
    }

    /** "  Amazon   SDE " and "amazon sde" are the same search. */
    static String normalize(String query) {
        return query.strip().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
    }
}
