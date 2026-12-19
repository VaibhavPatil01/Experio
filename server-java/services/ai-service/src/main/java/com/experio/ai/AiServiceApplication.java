package com.experio.ai;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

/**
 * Everything that needs an LLM or a vector database: embeddings, semantic search, recommendations,
 * RAG chat and resume analysis.
 * <p>
 * Kept apart from core-service because its load profile is completely different: slow, expensive,
 * rate-limited calls to Gemini. A burst of AI traffic (or a Gemini outage) must not slow down
 * ordinary reads and writes of posts, and this service can be scaled or throttled on its own.
 */
@SpringBootApplication
@ConfigurationPropertiesScan
public class AiServiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(AiServiceApplication.class, args);
    }
}
