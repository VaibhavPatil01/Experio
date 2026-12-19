package com.experio.ai.posts;

import com.experio.ai.events.InvalidEventException;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.header.Header;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

/**
 * Keeps the post index in sync with core-service.
 * <p>
 * No inbox table here (unlike notification-service): every operation is idempotent by nature.
 * Upserting a point under the post id twice leaves one point, deleting twice deletes once, and the
 * fingerprint check makes a repeated upsert skip the Gemini call. Idempotent handling is simpler than
 * de-duplication whenever the operation allows it.
 * <p>
 * Unknown event types are skipped on purpose (forward compatibility), as in notification-service.
 */
@Component
class PostEventsConsumer {

    private static final Logger log = LoggerFactory.getLogger(PostEventsConsumer.class);

    private final PostIndex index;
    private final JsonMapper jsonMapper;

    PostEventsConsumer(PostIndex index, JsonMapper jsonMapper) {
        this.index = index;
        this.jsonMapper = jsonMapper;
    }

    @KafkaListener(id = "post-events", idIsGroup = false, topics = "${experio.kafka.post-events-topic}")
    void onEvent(ConsumerRecord<String, String> record) {
        String type = header(record, "ce_type");
        switch (type) {
            case PostEventPayloads.PUBLISHED, PostEventPayloads.UPDATED -> {
                PostSnapshot post = jsonMapper.readValue(record.value(), PostEventPayloads.PostChanged.class).validated();
                requireKeyMatches(record, post.postId());
                PostIndex.Outcome outcome = index.upsert(post);
                log.debug("{} post {} v{}: {}", type, post.postId(), post.version(), outcome);
            }
            case PostEventPayloads.DELETED -> {
                UUID postId = jsonMapper.readValue(record.value(), PostEventPayloads.PostDeleted.class).validated();
                requireKeyMatches(record, postId);
                index.delete(postId);
                log.debug("Removed post {} from the index", postId);
            }
            case null, default -> log.debug("Ignoring event type {} at {}-{}@{}",
                    type, record.topic(), record.partition(), record.offset());
        }
    }

    /**
     * The key decides the partition, and only events in the same partition are ordered. An event keyed
     * by something else than its post id could overtake (or be overtaken by) that post's other events,
     * so it is rejected instead of being applied in a possibly wrong order.
     */
    private static void requireKeyMatches(ConsumerRecord<String, String> record, UUID postId) {
        if (!postId.toString().equals(record.key())) {
            throw new InvalidEventException("Record key " + record.key() + " is not the post id " + postId);
        }
    }

    private static String header(ConsumerRecord<String, String> record, String name) {
        Header header = record.headers().lastHeader(name);
        return header == null ? null : new String(header.value(), StandardCharsets.UTF_8);
    }
}
