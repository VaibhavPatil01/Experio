-- V11: The trace context of the request that wrote the event.
--
-- The relay publishes the event later, on its own thread, where the request's trace is long gone.
-- Storing the W3C "traceparent" (00-<trace id>-<span id>-<flags>, always 55 characters) lets the relay
-- continue that trace, so one trace shows: request -> outbox -> Kafka -> every consumer.
-- NULL when nothing was traced (tracing off, or not sampled).

ALTER TABLE outbox_events ADD COLUMN trace_parent VARCHAR(55);
