package com.experio.core.post;

/**
 * All post events share one aggregate type, so they share one Kafka topic and one key (the post id):
 * "published", "updated" and "deleted" of the same post are always consumed in that order.
 */
final class PostEvents {

    static final String AGGREGATE_TYPE = "post";

    private PostEvents() {
    }
}
