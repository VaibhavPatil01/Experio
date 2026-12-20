package com.experio.ai.privacy;

import com.experio.ai.Await;
import com.experio.ai.IntegrationTest;
import com.experio.ai.posts.PostPayload;
import com.experio.ai.vector.VectorIndex;
import io.qdrant.client.PointIdFactory;
import io.qdrant.client.QdrantClient;
import io.qdrant.client.WithPayloadSelectorFactory;
import io.qdrant.client.WithVectorsSelectorFactory;
import io.qdrant.client.grpc.JsonWithInt.Value;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.experio.ai.PostEvents.published;
import static com.experio.ai.UserEvents.onPartition;
import static com.experio.ai.UserEvents.profileUpdated;
import static com.experio.ai.UserEvents.userDeleted;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * "user.deleted.v1" from core-service (real Kafka) → chats and resume analyses gone (real PostgreSQL),
 * profile vector gone and post authorship forgotten (real Qdrant), and nothing can come back afterwards.
 */
@IntegrationTest
class AccountErasureIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private KafkaTemplate<String, String> kafkaTemplate;

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private QdrantClient qdrant;

    @Autowired
    @Qualifier("postVectors")
    private VectorIndex postVectors;

    @Autowired
    @Qualifier("userVectors")
    private VectorIndex userVectors;

    private final UUID leaving = UUID.randomUUID();
    private final UUID staying = UUID.randomUUID();
    private final String w = "w" + UUID.randomUUID().toString().replace("-", "").substring(0, 10);

    @Test
    void aDeletedAccount_isErasedEverywhere_butItsPostsStaySearchable() throws Exception {
        for (UUID user : List.of(leaving, staying)) {
            send(profileUpdated(user, 1, "[\"java\",\"" + w + "\"]"));
            Await.until(() -> userVectors.vectorOf(user).isPresent());
            createChat(user);
            insertAnalysis(user);
        }
        UUID leavingsPost = index(published(UUID.randomUUID(), leaving, "Rounds " + w, "java " + w));
        UUID stayingsPost = index(published(UUID.randomUUID(), staying, "Rounds " + w, "java " + w));

        send(userDeleted(leaving));
        send(userDeleted(leaving)); // at-least-once delivery: the same event again is harmless

        // The last step of the erase: once it is visible, the earlier ones have run
        Await.until(() -> !postPayload(leavingsPost).containsKey(PostPayload.AUTHOR_ID));

        assertThat(userVectors.vectorOf(leaving)).isEmpty();
        assertThat(userVectors.textOf(leaving)).isEmpty();
        assertThat(rows("chat_sessions", leaving)).isZero();
        assertThat(rows("resume_analyses", leaving)).isZero();
        assertThat(rows("deleted_users", leaving)).isOne();
        // The post stays searchable (it is still readable in core-service), only the link to the person is gone
        assertThat(postVectors.vectorOf(leavingsPost)).isPresent();
        assertThat(postPayload(leavingsPost)).containsKey(PostPayload.TITLE);

        // Nobody else is touched
        assertThat(userVectors.vectorOf(staying)).isPresent();
        assertThat(rows("chat_sessions", staying)).isOne();
        assertThat(rows("resume_analyses", staying)).isOne();
        assertThat(postPayload(stayingsPost).get(PostPayload.AUTHOR_ID).getStringValue()).isEqualTo(staying.toString());
        assertThat(rows("deleted_users", staying)).isZero();
    }

    @Test
    void afterTheErase_theStillValidTokenCannotStartNewChats() throws Exception {
        eraseAndWait(leaving);

        mockMvc.perform(post("/api/v1/ai/chat/sessions").with(as(leaving))
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, containsString("invalid_token")))
                .andExpect(jsonPath("$.code").value("ACCOUNT_DELETED"));

        assertThat(rows("chat_sessions", leaving)).isZero();
    }

    @Test
    void lateEvents_cannotBringTheErasedDataBack() {
        eraseAndWait(leaving);

        // A post event written before the deletion but read after it (posts have their own topic)
        UUID post = index(published(UUID.randomUUID(), leaving, "Rounds " + w, "java " + w));
        assertThat(postPayload(post)).doesNotContainKey(PostPayload.AUTHOR_ID).containsKey(PostPayload.TITLE);

        // A replayed profile update, followed on the same partition by a probe user: once the probe is
        // indexed, the replay has been processed too
        send(onPartition(profileUpdated(leaving, 7, "[\"java\"]"), 0));
        UUID probe = UUID.randomUUID();
        send(onPartition(profileUpdated(probe, 1, "[\"java\"]"), 0));
        Await.until(() -> userVectors.vectorOf(probe).isPresent());

        assertThat(userVectors.vectorOf(leaving)).isEmpty();
    }

    // ---------------------------------------------------------------- helpers

    private void eraseAndWait(UUID user) {
        send(userDeleted(user));
        Await.until(() -> rows("deleted_users", user) == 1);
    }

    private void createChat(UUID user) throws Exception {
        mockMvc.perform(post("/api/v1/ai/chat/sessions").with(as(user))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"title\":\"Prep " + w + "\"}"))
                .andExpect(status().isCreated());
    }

    /** A finished analysis (the worker leaves COMPLETED rows alone). */
    private void insertAnalysis(UUID user) {
        UUID id = UUID.randomUUID();
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        jdbc.sql("""
                        INSERT INTO resume_analyses (id, user_id, status, resume_sha256, resume_text, target_role,
                            input_fingerprint, created_at, updated_at, completed_at)
                        VALUES (:id, :user, 'COMPLETED', :sha, 'Java developer, Spring Boot', 'Backend Engineer',
                            :fingerprint, :now, :now, :now)
                        """)
                .param("id", id)
                .param("user", user)
                .param("sha", "b".repeat(64))
                .param("fingerprint", id.toString().replace("-", "") + "0".repeat(32))
                .param("now", now)
                .update();
    }

    private UUID index(ProducerRecord<String, String> event) {
        send(event);
        UUID postId = UUID.fromString(event.key());
        Await.until(() -> postVectors.vectorOf(postId).isPresent());
        return postId;
    }

    private Map<String, Value> postPayload(UUID postId) {
        try {
            return qdrant.retrieveAsync(postVectors.collection(), List.of(PointIdFactory.id(postId)),
                            WithPayloadSelectorFactory.enable(true), WithVectorsSelectorFactory.enable(false), null)
                    .get().getFirst().getPayloadMap();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private long rows(String table, UUID user) {
        return jdbc.sql("SELECT count(*) FROM " + table + " WHERE user_id = :user")
                .param("user", user)
                .query(Long.class)
                .single();
    }

    private void send(ProducerRecord<String, String> record) {
        kafkaTemplate.send(record).join();
    }

    private static RequestPostProcessor as(UUID user) {
        return jwt().jwt(token -> token.subject(user.toString()).claim("roles", List.of("USER")));
    }
}
