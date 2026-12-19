package com.experio.ai.vector;

import io.qdrant.client.QdrantClient;
import org.springframework.ai.embedding.BatchingStrategy;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.vectorstore.qdrant.QdrantVectorStore;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * One {@link QdrantVectorStore} per collection. Spring AI's auto-configuration creates a single store
 * for a single collection; declaring our own two makes it back off ({@code @ConditionalOnMissingBean}),
 * while its Qdrant client, connection details and batching strategy are still reused.
 * <p>
 * The stores are beans (not just objects built here) so Spring calls their {@code afterPropertiesSet},
 * which creates a missing collection with cosine distance and the embedding model's dimensions.
 */
@Configuration(proxyBeanMethods = false)
public class VectorIndexConfig {

    /** Bump when PostDocumentBuilder or the post metadata changes (every post is then re-embedded on its next event). */
    private static final int POST_DOCUMENT_FORMAT = 1;
    private static final int USER_DOCUMENT_FORMAT = 1;

    @Bean
    QdrantVectorStore postVectorStore(QdrantClient qdrant, EmbeddingModel embeddingModel,
                                      BatchingStrategy batchingStrategy, CollectionProperties collections) {
        return store(qdrant, embeddingModel, batchingStrategy, collections.posts());
    }

    @Bean
    QdrantVectorStore userVectorStore(QdrantClient qdrant, EmbeddingModel embeddingModel,
                                      BatchingStrategy batchingStrategy, CollectionProperties collections) {
        return store(qdrant, embeddingModel, batchingStrategy, collections.users());
    }

    @Bean
    VectorIndex postVectors(@Qualifier("postVectorStore") QdrantVectorStore store, QdrantClient qdrant,
                            CollectionProperties collections) {
        VectorIndex index = new VectorIndex(collections.posts(), store, qdrant, POST_DOCUMENT_FORMAT);
        index.ensureKeywordIndex("authorId"); // "not my own posts" in recommendations
        return index;
    }

    @Bean
    VectorIndex userVectors(@Qualifier("userVectorStore") QdrantVectorStore store, QdrantClient qdrant,
                            CollectionProperties collections) {
        return new VectorIndex(collections.users(), store, qdrant, USER_DOCUMENT_FORMAT);
    }

    private static QdrantVectorStore store(QdrantClient qdrant, EmbeddingModel embeddingModel,
                                           BatchingStrategy batchingStrategy, String collection) {
        return QdrantVectorStore.builder(qdrant, embeddingModel)
                .collectionName(collection)
                .initializeSchema(true)
                .batchingStrategy(batchingStrategy)
                .build();
    }
}
