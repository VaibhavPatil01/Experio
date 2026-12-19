package com.experio.core.profile;

import java.util.UUID;

/**
 * Published after a user changes their profile. Today nobody listens; later it goes to Kafka so the
 * ai-service can refresh the user's embedding for recommendations (the Node app did this in-process).
 */
public record ProfileUpdatedEvent(UUID userId, long version) {
}
