package com.experio.core.outbox;

import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationRegistry;
import io.micrometer.observation.transport.ReceiverContext;
import io.micrometer.tracing.TraceContext;
import io.micrometer.tracing.Tracer;
import io.micrometer.tracing.propagation.Propagator;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.Map;

/**
 * Carries a request's trace across the outbox, which is a queue: the event is written inside the
 * request, but published later by the relay on another thread, where that trace no longer exists.
 * <ul>
 *   <li>Writing: the current trace context is stored with the row as a W3C {@code traceparent}.</li>
 *   <li>Relaying: the publish runs as an observation whose parent is that stored context, the same
 *       way a Kafka consumer continues the trace from a record's header. The Kafka send inside it
 *       becomes its child and writes {@code traceparent} into the record headers for the consumers.</li>
 * </ul>
 * The observation also yields the {@code outbox.relay} timer (publish latency, per event type).
 */
@Component
class OutboxTracing {

    static final String TRACEPARENT = "traceparent";

    private final Tracer tracer;
    private final Propagator propagator;
    private final ObservationRegistry observations;

    /** Tracer and Propagator are absent when tracing is off (e.g. most tests): then nothing is stored. */
    OutboxTracing(ObjectProvider<Tracer> tracer, ObjectProvider<Propagator> propagator,
                  ObjectProvider<ObservationRegistry> observations) {
        this.tracer = tracer.getIfAvailable(() -> Tracer.NOOP);
        this.propagator = propagator.getIfAvailable(() -> Propagator.NOOP);
        this.observations = observations.getIfAvailable(() -> ObservationRegistry.NOOP);
    }

    /** The current trace as a W3C traceparent, or null when nothing is being traced. */
    String currentTraceParent() {
        TraceContext context = tracer.currentTraceContext().context();
        if (context == null) {
            return null;
        }
        Map<String, String> carrier = new HashMap<>();
        propagator.inject(context, carrier, Map::put);
        return carrier.get(TRACEPARENT);
    }

    /** Runs {@code publish} in the trace stored with the message (a new trace if it has none). */
    void publishInTrace(OutboxMessage message, Observation.CheckedRunnable<Exception> publish) throws Exception {
        Map<String, String> carrier = message.traceParent() == null ? Map.of() : Map.of(TRACEPARENT, message.traceParent());
        ReceiverContext<Map<String, String>> context = new ReceiverContext<>(Map::get);
        context.setCarrier(carrier);
        context.setRemoteServiceName("outbox");

        Observation.createNotStarted("outbox.relay", () -> context, observations)
                .contextualName("outbox relay " + message.eventType())
                // Low cardinality: becomes a metric tag. A handful of event types, never ids.
                .lowCardinalityKeyValue("event.type", message.eventType())
                // High cardinality: on the span only, never on the metric
                .highCardinalityKeyValue("event.id", message.eventId().toString())
                .observeChecked(publish);
    }
}
