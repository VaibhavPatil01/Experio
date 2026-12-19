package com.experio.notification.events;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.UUID;

@Repository
class ProcessedEventRepository {

    private final JdbcClient jdbc;

    ProcessedEventRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Records the event as processed. Atomic check-and-set: of two concurrent deliveries of the same
     * event, exactly one INSERT wins; the other gets "0 rows" (it waits for the winner's transaction,
     * then sees the conflict).
     *
     * @return true the first time, false for a duplicate delivery
     */
    boolean markProcessed(UUID eventId, String eventType) {
        return jdbc.sql("""
                        INSERT INTO processed_events (event_id, event_type) VALUES (:eventId, :eventType)
                        ON CONFLICT (event_id) DO NOTHING
                        """)
                .param("eventId", eventId)
                .param("eventType", eventType)
                .update() == 1;
    }
}
