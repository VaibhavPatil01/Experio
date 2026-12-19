package com.experio.core.outbox;

/** Where the relay sends events: Kafka in real environments, the log when no broker is around (tests). */
public enum OutboxTransport {
    KAFKA,
    LOG
}
