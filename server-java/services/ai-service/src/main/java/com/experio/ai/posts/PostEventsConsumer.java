package com.experio.ai.posts;

import com.experio.ai.events.EventRecords;
import com.experio.ai.matching.PostMatchNotifier;
import com.experio.ai.vector.VectorIndex;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.util.UUID;

/**
 * Keeps the post index in sync with core-service, and announces newly published posts to the users
 * whose profile matches them ({@link PostMatchNotifier}).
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
    private final PostMatchNotifier matchNotifier;
    private final JsonMapper jsonMapper;

    PostEventsConsumer(PostIndex index, PostMatchNotifier matchNotifier, JsonMapper jsonMapper) {
        this.index = index;
        this.matchNotifier = matchNotifier;
        this.jsonMapper = jsonMapper;
    }

    @KafkaListener(id = "post-events", idIsGroup = false, topics = "${experio.kafka.post-events-topic}")
    void onEvent(ConsumerRecord<String, String> record) {
        String type = EventRecords.type(record);
        switch (type) {
            case PostEventPayloads.PUBLISHED, PostEventPayloads.UPDATED -> {
                PostSnapshot post = jsonMapper.readValue(record.value(), PostEventPayloads.PostChanged.class).validated();
                EventRecords.requireKey(record, post.postId());
                VectorIndex.Outcome outcome = index.upsert(post);
                log.debug("{} post {} v{}: {}", type, post.postId(), post.version(), outcome);
                // Only a new post is news; an edit must not notify the same users again. Runs even when
                // the upsert was UNCHANGED: a redelivery may be the retry of a failed announcement.
                if (PostEventPayloads.PUBLISHED.equals(type)) {
                    matchNotifier.postPublished(post);
                }
            }
            case PostEventPayloads.DELETED -> {
                UUID postId = jsonMapper.readValue(record.value(), PostEventPayloads.PostDeleted.class).validated();
                EventRecords.requireKey(record, postId);
                index.delete(postId);
                log.debug("Removed post {} from the index", postId);
            }
            case null, default -> log.debug("Ignoring event type {} at {}-{}@{}",
                    type, record.topic(), record.partition(), record.offset());
        }
    }
}
