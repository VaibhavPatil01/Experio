package com.experio.core.user;

import com.experio.core.common.events.IntegrationEvent;

import java.util.UUID;

/**
 * A user deleted their account. Every service that keeps data about the user erases it when this
 * arrives (ai-service: profile vector, chats, resume analyses; notification-service: notifications).
 * <p>
 * Same aggregate ("user") and so the same topic and key as {@code profile.updated.v1}: Kafka keeps
 * the order, so a profile update can never arrive after the deletion and bring the profile back.
 */
public record UserDeletedEvent(UUID userId) implements IntegrationEvent {

    @Override
    public String eventType() {
        return "user.deleted.v1";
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
