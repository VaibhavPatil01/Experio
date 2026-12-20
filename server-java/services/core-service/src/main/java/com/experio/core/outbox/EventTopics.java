package com.experio.core.outbox;

/**
 * Kafka topics owned by core-service: one topic per aggregate type, named
 * {@code experio.<aggregate>.events}. Consumers subscribe by these exact names, so they are a public
 * contract just like the event payloads.
 * <p>
 * One topic per aggregate (not one per event type) keeps every event of one aggregate in one ordered
 * stream: "profile.updated" can never overtake an earlier event of the same user.
 */
public final class EventTopics {

    public static final String COMMENT_EVENTS = "experio.comment.events";
    public static final String USER_EVENTS = "experio.user.events";
    public static final String POST_EVENTS = "experio.post.events";

    private EventTopics() {
    }

    /**
     * @throws IllegalArgumentException for an aggregate type without a topic. The relay records it as a
     *                                  failed send, so the event is retried and finally parked, not lost
     */
    static String forAggregate(String aggregateType) {
        return switch (aggregateType) {
            case "comment" -> COMMENT_EVENTS;
            case "user" -> USER_EVENTS;
            case "post" -> POST_EVENTS;
            default -> throw new IllegalArgumentException("No Kafka topic for aggregate type '" + aggregateType + "'");
        };
    }
}
