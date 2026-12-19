package com.experio.core.outbox;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Placeholder transport until Kafka is added (next step): "publishes" by logging. Lets the whole
 * outbox pipeline run end to end today. Payloads are logged only at DEBUG.
 */
@Component
class LoggingOutboxMessageSender implements OutboxMessageSender {

    private static final Logger log = LoggerFactory.getLogger(LoggingOutboxMessageSender.class);

    @Override
    public void send(OutboxMessage message) {
        log.info("Outbox event {} type={} key={}", message.eventId(), message.eventType(), message.aggregateId());
        log.debug("Outbox event {} payload={}", message.eventId(), message.payload());
    }
}
