package com.experio.core.outbox;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * Transport for environments without a broker ({@code experio.outbox.transport=log}, used by tests):
 * "publishes" by logging, so the outbox pipeline still runs end to end. Payloads are logged only at DEBUG.
 * Never use it where real consumers exist: events would be marked published without reaching anyone.
 */
@Component
@ConditionalOnProperty(name = "experio.outbox.transport", havingValue = "log")
class LoggingOutboxMessageSender implements OutboxMessageSender {

    private static final Logger log = LoggerFactory.getLogger(LoggingOutboxMessageSender.class);

    @Override
    public void send(OutboxMessage message) {
        log.info("Outbox event {} type={} key={}", message.eventId(), message.eventType(), message.aggregateId());
        log.debug("Outbox event {} payload={}", message.eventId(), message.payload());
    }
}
