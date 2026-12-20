package com.experio.core.outbox;

import com.experio.core.common.events.IntegrationEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.util.UUID;

/**
 * Turns every published {@link IntegrationEvent} into an outbox row.
 * <p>
 * A plain {@code @EventListener} runs synchronously, in the publisher's thread and transaction, so the
 * row commits or rolls back together with the business change. (Not {@code @TransactionalEventListener
 * (AFTER_COMMIT)}: by then the transaction is over, and a crash right there would lose the event,
 * which is exactly the dual-write problem the outbox exists to solve.)
 * <p>
 * {@code Propagation.MANDATORY} makes "publish outside a transaction" fail loudly instead of quietly
 * writing the row in a transaction of its own, which would bring the dual write back.
 */
@Component
class OutboxWriter {

    private final OutboxRepository repository;
    private final OutboxTracing tracing;
    private final JsonMapper jsonMapper;
    private final Clock clock;

    OutboxWriter(OutboxRepository repository, OutboxTracing tracing, JsonMapper jsonMapper, Clock clock) {
        this.repository = repository;
        this.tracing = tracing;
        this.jsonMapper = jsonMapper;
        this.clock = clock;
    }

    @EventListener
    @Transactional(propagation = Propagation.MANDATORY)
    public void on(IntegrationEvent event) {
        repository.append(new OutboxMessage(
                UUID.randomUUID(),
                event.eventType(),
                event.aggregateType(),
                event.aggregateId(),
                clock.instant(),
                jsonMapper.writeValueAsString(event),
                // Same thread as the request: its trace is still current here
                tracing.currentTraceParent()));
    }
}
