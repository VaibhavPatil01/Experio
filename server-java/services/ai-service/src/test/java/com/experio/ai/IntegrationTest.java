package com.experio.ai;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Full application against real Qdrant and Kafka. Every class using it shares one cached Spring
 * context (and one set of containers), because the configuration is identical.
 * <p>
 * Gemini is switched off ({@code spring.ai.model.embedding.text=none}) and replaced by
 * {@link FakeEmbeddingModel}. The API key is a dummy: Spring AI's connection bean still needs one to
 * start, but no request is ever sent with it.
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@SpringBootTest(properties = {
        "spring.ai.model.embedding.text=none",
        "spring.ai.google.genai.embedding.api-key=test-key-never-used",
        // The production thresholds are tuned for Gemini; the fake's bag-of-words scores are lower
        "experio.ai.search.search-min-similarity=0.2",
        "experio.ai.search.match-floor=0.0",
        "experio.ai.search.match-ceiling=0.5"
})
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
public @interface IntegrationTest {
}
