package com.experio.core.common.events;

import java.util.UUID;

/**
 * A domain event that other services may consume. Publishing one through Spring's
 * {@code ApplicationEventPublisher} stores it in the transactional outbox, which delivers it later.
 * <p>
 * The implementing record IS the public payload (serialized as JSON), so treat its components like a
 * public API: add fields freely, but renaming or removing one is a breaking change that needs a new
 * {@link #eventType()} version ({@code ".v2"}) while the old one is still produced.
 * <p>
 * Keep payloads small and free of personal data: ids, not names or emails. Consumers that need more
 * ask the owning service (and get the current value, not a stale copy).
 */
public interface IntegrationEvent {

    /** Versioned, dot-separated name, e.g. {@code "comment.added.v1"}. */
    String eventType();

    /** What the event is about, e.g. {@code "comment"}, {@code "user"}. */
    String aggregateType();

    /** Id of that aggregate; events of the same aggregate are delivered in order. */
    UUID aggregateId();
}
