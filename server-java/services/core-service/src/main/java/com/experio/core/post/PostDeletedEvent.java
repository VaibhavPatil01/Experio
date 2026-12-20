package com.experio.core.post;

import com.experio.core.common.events.IntegrationEvent;

import java.util.UUID;

/** A post was deleted; consumers must forget every copy of it. */
public record PostDeletedEvent(UUID postId) implements IntegrationEvent {

    @Override
    public String eventType() {
        return "post.deleted.v1";
    }

    @Override
    public String aggregateType() {
        return PostEvents.AGGREGATE_TYPE;
    }

    @Override
    public UUID aggregateId() {
        return postId;
    }
}
