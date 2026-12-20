package com.experio.ai.matching;

import com.experio.ai.Await;
import com.experio.ai.IntegrationTest;
import com.experio.ai.PostEvents;
import com.experio.ai.vector.VectorIndex;
import com.jayway.jsonpath.JsonPath;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.header.Header;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.KafkaTemplate;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.UUID;

import static com.experio.ai.PostEvents.published;
import static com.experio.ai.PostEvents.updated;
import static com.experio.ai.UserEvents.profileUpdated;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Post published (real Kafka) → indexed (real Qdrant) → matched against user profiles → a
 * "post.matched.v1" event on experio.ai.events, read back here exactly as notification-service reads it.
 * <p>
 * The fake embedding model is "bag of words": a profile and a post that share the test's rare words
 * are close, a profile about something else is not.
 */
@IntegrationTest
class PostMatchIntegrationTest {

    private static final String AI_EVENTS = "experio.ai.events";

    @Autowired
    private KafkaTemplate<String, String> kafkaTemplate;

    @Autowired
    private ConsumerFactory<String, String> consumerFactory;

    @Autowired
    @Qualifier("postVectors")
    private VectorIndex postVectors;

    @Autowired
    @Qualifier("userVectors")
    private VectorIndex userVectors;

    private final String w = "w" + UUID.randomUUID().toString().replace("-", "").substring(0, 10);
    /** The words the post is about; a "fan" has them in their profile. */
    private final String topic = "kubernetes terraform observability prometheus grafana helm istio envoy argocd jaeger loki tempo " + w;
    /** The post text: the topic, stressed (repeated) so it outweighs the words every test post shares. */
    private final String postText = (topic + " ").repeat(3).strip();

    @Test
    void aNewPost_isAnnouncedToMatchingProfiles_butNotToItsAuthorOrUnrelatedUsers() {
        UUID fan = profile(topic);
        UUID author = profile(topic);
        UUID stranger = profile("watercolor pottery calligraphy origami");
        UUID post = UUID.randomUUID();

        kafkaTemplate.send(published(post, author, "Platform team rounds " + w, postText, Instant.now())).join();

        ConsumerRecord<String, String> event = awaitEvents(post, 1).getFirst();
        assertThat(header(event, "ce_type")).isEqualTo("post.matched.v1");
        assertThat(header(event, "ce_id")).isEqualTo(PostMatchedEvent.eventIdFor(post).toString());
        assertThat(header(event, "ce_source")).isEqualTo("/experio/ai-service");
        assertThat(header(event, "content-type")).isEqualTo("application/json");
        assertThat(Instant.parse(header(event, "ce_time"))).isBeforeOrEqualTo(Instant.now());

        assertThat(JsonPath.<String>read(event.value(), "$.postId")).isEqualTo(post.toString());
        List<String> recipients = JsonPath.read(event.value(), "$.matches[*].userId");
        assertThat(recipients).contains(fan.toString()).doesNotContain(author.toString(), stranger.toString());
        // A filter always yields a list; the topic match (~0.55 here) is far below the 100% mark (0.75)
        List<Number> percent = JsonPath.read(event.value(), "$.matches[?(@.userId == '" + fan + "')].matchPercent");
        assertThat(percent).singleElement().satisfies(p -> assertThat(p.intValue()).isBetween(0, 100));
        // Best match first
        List<Number> all = JsonPath.read(event.value(), "$.matches[*].matchPercent");
        assertThat(all.stream().map(Number::intValue).toList()).isSortedAccordingTo((a, b) -> b - a);
    }

    @Test
    void aRedeliveredPost_isAnnouncedWithTheSameEventId_soConsumersCanDropTheRepeat() {
        profile(topic);
        UUID post = UUID.randomUUID();
        ProducerRecord<String, String> publish = published(post, UUID.randomUUID(), "Rounds " + w, postText, Instant.now());

        kafkaTemplate.send(publish).join();
        kafkaTemplate.send(PostEvents.redelivery(publish)).join(); // at-least-once delivery: the same event again

        List<ConsumerRecord<String, String>> events = awaitEvents(post, 2);
        assertThat(events).extracting(e -> header(e, "ce_id")).containsOnly(PostMatchedEvent.eventIdFor(post).toString());
    }

    @Test
    void editsAndOldPosts_areNotAnnounced() {
        profile(topic);
        UUID edited = UUID.randomUUID();
        UUID old = UUID.randomUUID();
        UUID author = UUID.randomUUID();

        Instant writtenAt = Instant.now();
        kafkaTemplate.send(published(edited, author, "Rounds " + w, postText, writtenAt)).join();
        awaitEvents(edited, 1);
        // Still a recent post: only the "edits are not news" rule can stop this one
        kafkaTemplate.send(updated(edited, author, 1, "Rounds (edited) " + w, postText, writtenAt)).join();
        // A post replayed from history (e.g. a new consumer group reads the topic from the start)
        kafkaTemplate.send(published(old, author, "Rounds " + w, postText, Instant.now().minus(Duration.ofDays(30)))).join();

        Await.until(() -> postVectors.textOf(edited).orElse("").contains("(edited)"));
        Await.until(() -> postVectors.vectorOf(old).isPresent());
        assertThat(eventsFor(edited, Duration.ofSeconds(2))).hasSize(1);
        assertThat(eventsFor(old, Duration.ZERO)).isEmpty();
    }

    @Test
    void aPostNobodyMatches_publishesNothing() {
        UUID post = UUID.randomUUID();

        kafkaTemplate.send(published(post, UUID.randomUUID(), "Rounds " + w,
                "zxqv " + w + " unmatched vocabulary nobody has", Instant.now())).join();

        Await.until(() -> postVectors.vectorOf(post).isPresent());
        assertThat(eventsFor(post, Duration.ofSeconds(2))).isEmpty();
    }

    // ---------------------------------------------------------------- helpers

    /** A user whose profile is about {@code interests}, already embedded. */
    private UUID profile(String interests) {
        UUID user = UUID.randomUUID();
        String skills = "[\"" + String.join("\",\"", interests.split(" ")) + "\"]";
        kafkaTemplate.send(profileUpdated(user, 1, skills)).join();
        Await.until(() -> userVectors.vectorOf(user).isPresent());
        return user;
    }

    private List<ConsumerRecord<String, String>> awaitEvents(UUID post, int count) {
        List<ConsumerRecord<String, String>> events = eventsFor(post, Await.TIMEOUT, count);
        assertThat(events).as("post.matched.v1 events for %s", post).hasSize(count);
        return events;
    }

    private List<ConsumerRecord<String, String>> eventsFor(UUID post, Duration wait) {
        return eventsFor(post, wait, Integer.MAX_VALUE);
    }

    /** Reads experio.ai.events from the start until {@code count} records for the post or {@code wait} is over. */
    private List<ConsumerRecord<String, String>> eventsFor(UUID post, Duration wait, int count) {
        Properties overrides = new Properties();
        overrides.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        List<ConsumerRecord<String, String>> found = new ArrayList<>();
        try (Consumer<String, String> consumer = consumerFactory.createConsumer("match-check-" + UUID.randomUUID(), "test", null, overrides)) {
            consumer.subscribe(List.of(AI_EVENTS));
            // At least a few polls, so "nothing" means nothing was there, not "not assigned yet"
            Instant deadline = Instant.now().plus(wait).plusSeconds(3);
            while (found.size() < count && Instant.now().isBefore(deadline)) {
                consumer.poll(Duration.ofMillis(200)).forEach(record -> {
                    if (post.toString().equals(record.key())) {
                        found.add(record);
                    }
                });
            }
        }
        return found;
    }

    private static String header(ConsumerRecord<String, String> record, String name) {
        Header header = record.headers().lastHeader(name);
        return header == null ? null : new String(header.value(), StandardCharsets.UTF_8);
    }
}
