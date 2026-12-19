package com.experio.core.outbox;

/**
 * Delivers one message to the broker. Must block until the broker has acknowledged it (or fail):
 * the relay marks the event as published only after this method returns normally.
 * <p>
 * The relay depends on this interface, not on Kafka, so it can be tested without a broker and the
 * transport can change without touching the outbox logic.
 */
public interface OutboxMessageSender {

    void send(OutboxMessage message) throws Exception;
}
