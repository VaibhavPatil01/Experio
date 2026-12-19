package com.experio.core.post;

import com.experio.core.common.events.IntegrationEvent;

import java.util.UUID;

/**
 * A post was edited; carries the complete new state, not a diff, so a consumer that missed earlier
 * events still ends up correct. Votes, views and comments do not raise this event.
 */
public record PostUpdatedEvent(PostSnapshot post) implements IntegrationEvent {

    @Override
    public String eventType() {
        return "post.updated.v1";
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
