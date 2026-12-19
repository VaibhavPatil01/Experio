package com.experio.ai.posts;

import com.experio.ai.Await;
import com.experio.ai.FakeEmbeddingModel;
import com.experio.ai.IntegrationTest;
import io.qdrant.client.ConditionFactory;
import io.qdrant.client.PointIdFactory;
import io.qdrant.client.QdrantClient;
import io.qdrant.client.WithPayloadSelectorFactory;
import io.qdrant.client.WithVectorsSelectorFactory;
import io.qdrant.client.grpc.Common.Filter;
import io.qdrant.client.grpc.JsonWithInt.Value;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.header.Header;
import org.junit.jupiter.api.Test;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.kafka.config.KafkaListenerEndpointRegistry;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.KafkaTemplate;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.UUID;

import static com.experio.ai.PostEvents.DELETED;
import static com.experio.ai.PostEvents.PUBLISHED;
import static com.experio.ai.PostEvents.UPDATED;
import static com.experio.ai.PostEvents.changed;
import static com.experio.ai.PostEvents.deleted;
import static com.experio.ai.PostEvents.record;
import static com.experio.ai.PostEvents.snapshot;
import static com.experio.ai.TestcontainersConfiguration.POST_EVENTS;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Real Kafka, real Qdrant, fake embeddings: events go in exactly as core-service publishes them, and
 * the test waits for their effect in the Qdrant collection.
 * <p>
 * Each test uses fresh post ids, so tests don't see each other's points. Events of one post share a
 * key, so they are consumed in the order sent: waiting for the last one proves the earlier ones were
 * handled too.
 */
@IntegrationTest
class PostIndexingIntegrationTest {

    private static final String DLT = "experio.post.events.ai-service.dlt";
    private static final String COLLECTION = "experio_posts";

    @Autowired
    private KafkaTemplate<String, String> kafkaTemplate;

    @Autowired
    private ConsumerFactory<String, String> consumerFactory;

    @Autowired
    private KafkaListenerEndpointRegistry listeners;

    @Autowired
    private QdrantClient qdrant;

    @Autowired
    private VectorStore vectorStore;

    @Autowired
    private FakeEmbeddingModel embeddings;

    private final UUID postId = UUID.randomUUID();
    private final UUID authorId = UUID.randomUUID();
    private final String marker = "m" + UUID.randomUUID().toString().substring(0, 8);

    @Test
    void aPublishedPost_isEmbedded_storedWithItsMetadata_andFoundBySimilarity() {
        send(changed(PUBLISHED, postId, authorId, 0, "Initech Kafka interview " + marker));

        Map<String, Value> payload = awaitPoint(postId);
        assertThat(payload.get("postId").getStringValue()).isEqualTo(postId.toString());
        assertThat(payload.get("authorId").getStringValue()).isEqualTo(authorId.toString());
        assertThat(payload.get("anonymous").getBoolValue()).isTrue();
        assertThat(payload.get("company").getStringValue()).isEqualTo("Initech");
        assertThat(payload.get("technologies").getListValue().getValuesList())
                .extracting(Value::getStringValue).containsExactly("Java", "Kafka");
        assertThat(payload.get("createdAt").getStringValue()).isEqualTo("2026-12-01T08:30:00Z");
        assertThat(payload.get("version").getIntegerValue()).isZero();
        assertThat(payload.get("doc_content").getStringValue())
                .startsWith("Entity Type: Interview Experience")
                .contains("Hiring Type: Off Campus", "Round 1 (Technical Interview)", "consumer groups");

        List<Document> hits = vectorStore.similaritySearch(SearchRequest.builder()
                .query("Initech Kafka interview " + marker).topK(1).build());
        assertThat(hits).extracting(Document::getId).containsExactly(postId.toString());
    }

    @Test
    void anUpdate_replacesThePoint_insteadOfAddingASecondOne() {
        send(changed(PUBLISHED, postId, authorId, 0, "Old title " + marker));
        send(changed(UPDATED, postId, authorId, 1, "New title " + marker));

        Await.until(() -> point(postId).map(p -> p.get("version").getIntegerValue() == 1).orElse(false));
        assertThat(point(postId).orElseThrow().get("title").getStringValue()).isEqualTo("New title " + marker);
        assertThat(qdrantCountOf(postId)).isEqualTo(1);
    }

    @Test
    void aRedeliveredEvent_doesNotCallGeminiAgain() {
        var event = changed(PUBLISHED, postId, authorId, 0, "Redelivered " + marker);
        send(event);
        send(event); // at-least-once delivery: the same event again
        send(changed(UPDATED, postId, authorId, 1, "Changed " + marker));

        Await.until(() -> embeddings.embeddingsContaining("Changed " + marker) == 1);
        assertThat(embeddings.embeddingsContaining("Redelivered " + marker)).isEqualTo(1);
    }

    @Test
    void anOlderVersion_neverOverwritesANewerOne() {
        send(changed(UPDATED, postId, authorId, 5, "Version five " + marker));
        send(changed(UPDATED, postId, authorId, 4, "Version four " + marker)); // e.g. a manual replay
        send(changed(UPDATED, postId, authorId, 6, "Version six " + marker));

        Await.until(() -> embeddings.embeddingsContaining("Version six " + marker) == 1);
        assertThat(embeddings.embeddingsContaining("Version four " + marker)).isZero();
    }

    @Test
    void aDeletedPost_disappearsFromTheIndex() {
        send(changed(PUBLISHED, postId, authorId, 0, "Short-lived " + marker));
        awaitPoint(postId);

        send(deleted(postId));
        send(deleted(postId)); // a redelivered delete is harmless

        Await.until(() -> point(postId).isEmpty());
    }

    @Test
    void aTransientGeminiFailure_isRetried_andTheEventIsNotLost() {
        embeddings.failNextCalls(2); // e.g. "429 Too Many Requests" twice

        send(changed(PUBLISHED, postId, authorId, 0, "Retried " + marker));

        awaitPoint(postId);
        assertThat(dltRecordsWithKey(postId.toString(), Duration.ofSeconds(1))).isEmpty();
    }

    @Test
    void unknownEventTypes_areSkipped_withoutBlockingTheTopic() {
        send(record(postId.toString(), "post.featured.v1", "{\"anything\":true}"));
        send(changed(PUBLISHED, postId, authorId, 0, "After unknown " + marker));

        awaitPoint(postId);
        assertThat(dltRecordsWithKey(postId.toString(), Duration.ofSeconds(2))).isEmpty();
    }

    @Test
    void aPoisonEvent_goesToTheDeadLetterTopic_andLaterEventsStillFlow() {
        send(record(postId.toString(), PUBLISHED, "{not json"));
        send(changed(PUBLISHED, postId, authorId, 0, "After poison " + marker));

        awaitPoint(postId);
        List<ConsumerRecord<String, String>> dead = dltRecordsWithKey(postId.toString(), Await.TIMEOUT);
        assertThat(dead).hasSize(1);
        assertThat(dead.getFirst().value()).isEqualTo("{not json");
        assertThat(header(dead.getFirst(), "kafka_dlt-original-topic")).isEqualTo(POST_EVENTS);
    }

    @Test
    void anEventKeyedByAnotherId_isRejected_becauseItsOrderingIsNotGuaranteed() {
        String wrongKey = UUID.randomUUID().toString();
        send(record(wrongKey, PUBLISHED, snapshot(postId, authorId, 0, "Wrong key " + marker)));

        assertThat(dltRecordsWithKey(wrongKey, Await.TIMEOUT)).hasSize(1);
        assertThat(point(postId)).isEmpty();
    }

    @Test
    void anEventWithoutRequiredFields_goesStraightToTheDeadLetterTopic() {
        send(record(postId.toString(), DELETED, "{\"somethingElse\":1}"));

        assertThat(dltRecordsWithKey(postId.toString(), Await.TIMEOUT)).hasSize(1);
    }

    @Test
    void theListener_consumesAsTheServicesOwnGroup() {
        assertThat(listeners.getListenerContainer("post-events").getGroupId()).isEqualTo("ai-service");
    }

    // ---------------------------------------------------------------- helpers

    private void send(ProducerRecord<String, String> record) {
        kafkaTemplate.send(record).join();
    }

    private Map<String, Value> awaitPoint(UUID id) {
        Await.until(() -> point(id).isPresent());
        return point(id).orElseThrow();
    }

    private Optional<Map<String, Value>> point(UUID id) {
        try {
            return qdrant.retrieveAsync(COLLECTION, List.of(PointIdFactory.id(id)),
                            WithPayloadSelectorFactory.enable(true), WithVectorsSelectorFactory.enable(false), null)
                    .get().stream().findFirst().map(point -> point.getPayloadMap());
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /** Points whose payload says they belong to this post, whatever their point id. */
    private long qdrantCountOf(UUID id) {
        try {
            return qdrant.countAsync(COLLECTION, Filter.newBuilder()
                    .addMust(ConditionFactory.matchKeyword("postId", id.toString())).build(), true).get();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private List<ConsumerRecord<String, String>> dltRecordsWithKey(String key, Duration wait) {
        Properties overrides = new Properties();
        overrides.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        List<ConsumerRecord<String, String>> found = new ArrayList<>();
        try (Consumer<String, String> consumer = consumerFactory.createConsumer("dlt-check-" + UUID.randomUUID(), "test", null, overrides)) {
            consumer.subscribe(List.of(DLT));
            Instant deadline = Instant.now().plus(wait);
            while (found.isEmpty() && Instant.now().isBefore(deadline)) {
                consumer.poll(Duration.ofMillis(200)).forEach(record -> {
                    if (key.equals(record.key())) {
                        found.add(record);
                    }
                });
            }
        }
        return found;
    }

    private static String header(ConsumerRecord<String, String> record, String name) {
        Header header = record.headers().lastHeader(name);
        return Optional.ofNullable(header).map(h -> new String(h.value(), StandardCharsets.UTF_8)).orElse(null);
    }
}
