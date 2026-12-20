package com.experio.core.post;

import com.experio.core.common.events.IntegrationEvent;

import java.util.UUID;

/** A new post was created. Consumers index it (search, recommendations) or match it to readers. */
public record PostPublishedEvent(PostSnapshot post) implements IntegrationEvent {

    @Override
    public String eventType() {
        return "post.published.v1";
    }

    @Override
    public String aggregateType() {
        return PostEvents.AGGREGATE_TYPE;
    }

    @Override
    public UUID aggregateId() {
        return post.postId();
    }
}
