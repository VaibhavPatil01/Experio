package com.experio.ai;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Full application against real Qdrant, Kafka, PostgreSQL and Redis. Every class using it shares one
 * cached Spring context (and one set of containers), because the configuration is identical.
 * <p>
 * Gemini is switched off ({@code spring.ai.model.*=none}) and replaced by {@link FakeEmbeddingModel}
 * and {@link FakeChatModel}. The API keys are dummies: Spring AI's embedding connection bean still
 * needs one to start, but no request is ever sent with it.
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@SpringBootTest(properties = {
        "spring.ai.model.embedding.text=none",
        "spring.ai.model.chat=none",
        "spring.ai.google.genai.embedding.api-key=test-key-never-used",
        "spring.ai.google.genai.api-key=test-key-never-used",
        // The production thresholds are tuned for Gemini; the fake's bag-of-words scores are lower
        "experio.ai.search.search-min-similarity=0.2",
        "experio.ai.search.match-floor=0.0",
        "experio.ai.search.match-ceiling=0.5",
        "experio.ai.chat.source-min-similarity=0.2",
        // Measured with the fake: a profile sharing a post's topic scores ~0.55, unrelated ones <= 0.32
        "experio.ai.matching.min-similarity=0.45",
        // Small numbers, so tests reach the limits quickly
        "experio.ai.chat.summary-trigger=6",
        "experio.ai.chat.summary-keep-recent=2",
        "experio.ai.chat.stream-idle-timeout=2s",
        "experio.ai.quota.daily-limits.chat=5",
        "experio.ai.resume.source-min-similarity=0.2",
        // The resume queue: poll often, give up on a hanging model call quickly, retry at once
        "experio.ai.resume.poll-interval=100ms",
        "experio.ai.resume.call-timeout=2s",
        "experio.ai.resume.retry-delay=0s",
        "experio.ai.quota.daily-limits.resume=4"
})
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
public @interface IntegrationTest {
}
