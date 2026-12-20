package com.experio.ai.search;

import com.experio.ai.posts.PostPayload;
import com.experio.ai.users.UserIndex;
import com.experio.ai.vector.VectorIndex;
import io.qdrant.client.ConditionFactory;
import io.qdrant.client.PointIdFactory;
import io.qdrant.client.grpc.Common.Filter;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Three ways to find posts by meaning instead of by keywords. All of them end in the same nearest-
 * neighbour query on the posts collection; they differ only in where the query vector comes from:
 * <ul>
 *   <li><b>search</b>: the embedding of the user's text (one Gemini call, cached per query)</li>
 *   <li><b>similar</b>: the stored vector of a post (no Gemini call at all)</li>
 *   <li><b>recommendations</b>: the stored vector of the reader's profile (no Gemini call either)</li>
 * </ul>
 */
@Service
public class PostSearchService {

    private final VectorIndex posts;
    private final UserIndex users;
    private final EmbeddingModel embeddingModel;
    private final QueryEmbeddingCache queryCache;
    private final SearchProperties properties;

    PostSearchService(@Qualifier("postVectors") VectorIndex posts, UserIndex users, EmbeddingModel embeddingModel,
                      QueryEmbeddingCache queryCache, SearchProperties properties) {
        this.posts = posts;
        this.users = users;
        this.embeddingModel = embeddingModel;
        this.queryCache = queryCache;
        this.properties = properties;
    }

    /** Posts about what the text describes, best first; unrelated posts are cut off by a minimum similarity. */
    public List<PostMatch> search(String query, int limit) {
        List<Float> vector = queryCache.get(query, this::embed);
        return find(vector, Filter.getDefaultInstance(), limit, properties.searchMinSimilarity());
    }

    /** "More like this". Empty if the post is unknown or not indexed yet. */
    public List<PostMatch> similarTo(UUID postId, int limit) {
        Filter notItself = Filter.newBuilder()
                .addMustNot(ConditionFactory.hasId(PointIdFactory.id(postId)))
                .build();
        return posts.vectorOf(postId)
                .map(vector -> find(vector, notItself, limit, 0f))
                .orElse(List.of());
    }

    /** Posts closest to the reader's profile, never their own. */
    public Recommendations recommendFor(UUID userId, int limit) {
        Filter notMine = Filter.newBuilder()
                .addMustNot(ConditionFactory.matchKeyword(PostPayload.AUTHOR_ID, userId.toString()))
                .build();
        return users.vectorOf(userId)
                .map(vector -> new Recommendations(true, find(vector, notMine, limit, 0f)))
                .orElseGet(Recommendations::needsProfile);
    }

    /**
     * The "R" of RAG: the posts most relevant to a chat question, with their full text, best first.
     * Same embedding (and cache) as {@link #search}, but a stricter threshold chosen by the caller.
     */
    public List<RetrievedPost> retrieve(String question, int limit, float minSimilarity) {
        List<Float> vector = queryCache.get(question, this::embed);
        return posts.nearest(vector, Filter.getDefaultInstance(), limit, minSimilarity).stream()
                .map(RetrievedPost::from)
                .filter(post -> post.text() != null)
                .toList();
    }

    private List<PostMatch> find(List<Float> vector, Filter filter, int limit, float minSimilarity) {
        return posts.nearest(vector, filter, limit, minSimilarity).stream()
                .map(point -> PostMatch.from(point, properties))
                .toList();
    }

    private List<Float> embed(String text) {
        try {
            float[] embedding = embeddingModel.embed(text);
            List<Float> vector = new ArrayList<>(embedding.length);
            for (float value : embedding) {
                vector.add(value);
            }
            return List.copyOf(vector);
        } catch (RuntimeException e) {
            throw new AiUnavailableException("The embedding model is not available", e);
        }
    }
}
