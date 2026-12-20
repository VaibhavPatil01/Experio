package com.experio.ai.search;

import com.experio.ai.Await;
import com.experio.ai.FakeEmbeddingModel;
import com.experio.ai.IntegrationTest;
import com.experio.ai.vector.VectorIndex;
import com.jayway.jsonpath.JsonPath;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpHeaders;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.util.List;
import java.util.UUID;

import static com.experio.ai.PostEvents.published;
import static com.experio.ai.UserEvents.profileEmptied;
import static com.experio.ai.UserEvents.profileUpdated;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Search, similar posts and recommendations over real Qdrant, fed through real Kafka events.
 * <p>
 * The collections are shared with the other tests, so each test invents its own rare words ({@code w})
 * and puts them in its posts: only its own posts can then be the best matches.
 */
@IntegrationTest
class SearchApiIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private KafkaTemplate<String, String> kafkaTemplate;

    @Autowired
    @Qualifier("postVectors")
    private VectorIndex postVectors;

    @Autowired
    private FakeEmbeddingModel embeddings;

    private final String w = "w" + UUID.randomUUID().toString().replace("-", "").substring(0, 10);

    // ---------------------------------------------------------------- search

    @Test
    void search_findsPostsByMeaning_bestFirst_withoutEverExposingTheAuthor() throws Exception {
        UUID best = UUID.randomUUID();
        UUID weaker = UUID.randomUUID();
        index(published(best, UUID.randomUUID(), "Glacier " + w, "glacier penguin tundra " + w + " expedition"));
        index(published(weaker, UUID.randomUUID(), "Penguin " + w, "penguin colony " + w));

        String body = mockMvc.perform(get("/api/v1/ai/search").param("q", "glacier penguin tundra " + w))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.posts[0].postId").value(best.toString()))
                .andExpect(jsonPath("$.posts[0].company").value("Initech"))
                .andExpect(jsonPath("$.posts[0].technologies[1]").value("Kafka"))
                .andExpect(jsonPath("$.posts[0].createdAt").value("2026-12-01T08:30:00Z"))
                .andReturn().getResponse().getContentAsString();

        List<String> ids = JsonPath.read(body, "$.posts[*].postId");
        assertThat(ids).contains(weaker.toString());
        Number first = JsonPath.read(body, "$.posts[0].similarity");
        Number second = JsonPath.read(body, "$.posts[1].similarity");
        assertThat(first.doubleValue()).isGreaterThanOrEqualTo(second.doubleValue());
        int match = JsonPath.read(body, "$.posts[0].matchPercent");
        assertThat(match).isBetween(0, 100);
        // The index knows the author (even of anonymous posts); a response never does
        assertThat(body).doesNotContain("authorId");
    }

    @Test
    void search_returnsNothing_whenNothingIsRelated() throws Exception {
        mockMvc.perform(get("/api/v1/ai/search").param("q", "zq" + w + " xv" + w))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.posts").isEmpty());
    }

    @Test
    void search_embedsARepeatedQueryOnlyOnce() throws Exception {
        mockMvc.perform(get("/api/v1/ai/search").param("q", "  Quokka " + w + "   Archive ")).andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/ai/search").param("q", "quokka " + w + " archive")).andExpect(status().isOk());

        assertThat(embeddings.embeddingsContaining("quokka " + w + " archive")).isEqualTo(1);
    }

    @Test
    void search_validatesTheQuery() throws Exception {
        mockMvc.perform(get("/api/v1/ai/search")).andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/v1/ai/search").param("q", "a")).andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/v1/ai/search").param("q", "x".repeat(301))).andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/v1/ai/search").param("q", "kafka").param("limit", "50"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void search_answers503_whenTheEmbeddingModelIsDown() throws Exception {
        mockMvc.perform(get("/api/v1/ai/search").param("q", FakeEmbeddingModel.FAILING_WORD + " " + w))
                .andExpect(status().isServiceUnavailable())
                .andExpect(header().string(HttpHeaders.RETRY_AFTER, "30"))
                .andExpect(jsonPath("$.code").value("AI_UNAVAILABLE"))
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.not(
                        org.hamcrest.Matchers.containsString("429"))));
    }

    // ---------------------------------------------------------------- similar posts

    @Test
    void similar_returnsTheClosestOtherPosts_neverThePostItself_andCallsNoModel() throws Exception {
        UUID post = UUID.randomUUID();
        UUID twin = UUID.randomUUID();
        index(published(post, UUID.randomUUID(), "Volcano " + w, "volcano magma basalt " + w + " caldera"));
        index(published(twin, UUID.randomUUID(), "Volcano trip " + w, "volcano magma basalt " + w + " lava"));
        long embeddedBefore = embeddings.embeddingsContaining(w);

        String body = mockMvc.perform(get("/api/v1/ai/posts/{id}/similar", post).param("limit", "5"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.posts[0].postId").value(twin.toString()))
                .andReturn().getResponse().getContentAsString();

        assertThat(JsonPath.<List<String>>read(body, "$.posts[*].postId")).doesNotContain(post.toString());
        assertThat(embeddings.embeddingsContaining(w)).as("the stored vector is reused").isEqualTo(embeddedBefore);
    }

    @Test
    void similar_isEmpty_forAPostThatIsNotIndexed() throws Exception {
        mockMvc.perform(get("/api/v1/ai/posts/{id}/similar", UUID.randomUUID()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.posts").isEmpty());
    }

    // ---------------------------------------------------------------- recommendations

    @Test
    void recommendations_needAToken() throws Exception {
        mockMvc.perform(get("/api/v1/ai/recommendations")).andExpect(status().isUnauthorized());
    }

    @Test
    void recommendations_matchTheReadersProfile_butNeverRecommendTheirOwnPosts() throws Exception {
        UUID reader = UUID.randomUUID();
        UUID othersPost = UUID.randomUUID();
        UUID ownPost = UUID.randomUUID();
        index(published(othersPost, UUID.randomUUID(), "Orchid " + w, "orchid botany greenhouse " + w));
        index(published(ownPost, reader, "Orchid notes " + w, "orchid botany greenhouse " + w));

        send(profileUpdated(reader, 1, "[\"orchid\",\"botany\",\"greenhouse\",\"" + w + "\"]"));
        Await.until(() -> personalized(reader));

        String body = mockMvc.perform(recommendations(reader))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.personalized").value(true))
                .andExpect(jsonPath("$.posts[0].postId").value(othersPost.toString()))
                .andReturn().getResponse().getContentAsString();
        assertThat(JsonPath.<List<String>>read(body, "$.posts[*].postId")).doesNotContain(ownPost.toString());
    }

    @Test
    void recommendations_areNotPersonalized_untilTheProfileSaysSomething() throws Exception {
        UUID reader = UUID.randomUUID();

        mockMvc.perform(recommendations(reader))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.personalized").value(false))
                .andExpect(jsonPath("$.posts").isEmpty());

        send(profileUpdated(reader, 1, "[\"" + w + "\"]"));
        Await.until(() -> personalized(reader));

        // Clearing the profile forgets the old taste instead of recommending from it forever
        send(profileEmptied(reader, 2));
        Await.until(() -> !personalized(reader));
    }

    // ---------------------------------------------------------------- helpers

    private void index(ProducerRecord<String, String> event) {
        send(event);
        UUID postId = UUID.fromString(event.key());
        Await.until(() -> postVectors.vectorOf(postId).isPresent());
    }

    private void send(ProducerRecord<String, String> record) {
        kafkaTemplate.send(record).join();
    }

    private boolean personalized(UUID reader) {
        try {
            String body = mockMvc.perform(recommendations(reader)).andReturn().getResponse().getContentAsString();
            return JsonPath.read(body, "$.personalized");
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static MockHttpServletRequestBuilder recommendations(UUID reader) {
        return get("/api/v1/ai/recommendations").param("limit", "20").with(as(reader));
    }

    private static RequestPostProcessor as(UUID user) {
        return jwt().jwt(token -> token.subject(user.toString()).claim("roles", List.of("USER")));
    }
}
