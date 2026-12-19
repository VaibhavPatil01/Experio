package com.experio.core.profile;

import com.experio.core.common.events.IntegrationEvent;

import java.util.UUID;

/**
 * A user changed their profile. Goes through the outbox to ai-service, which refreshes the user's
 * embedding for recommendations (the Node app did this in-process).
 * <p>
 * Carries the new profile itself (event-carried state transfer), so ai-service never has to call
 * core-service back. Adding the {@code profile} field kept the type at v1: consumers ignore fields
 * they don't know, so the change is backward compatible.
 *
 * @param version the profile version after the change: with at-least-once delivery a consumer may see
 *                an old event again, and can ignore any version lower than the one it already processed
 */
public record ProfileUpdatedEvent(UUID userId, long version, ProfileSnapshot profile) implements IntegrationEvent {

    @Override
    public String eventType() {
        return "profile.updated.v1";
    }

    @Override
    public String aggregateType() {
        return "user";
    }

    @Override
    public UUID aggregateId() {
        return userId;
    }
}
