-- V10: Transactional outbox.
--
-- Business code never talks to the message broker directly. It inserts the event into this table in
-- the SAME transaction as the business change, so both are committed or neither is. A background
-- relay later reads pending rows and publishes them (at-least-once delivery).

CREATE TABLE outbox_events (
    -- Publishing order. NOTE: sequence order is not commit order (two transactions can commit in the
    -- opposite order of their ids); that is fine because ordering is only promised per aggregate,
    -- and writes to one aggregate are already serialized by its row lock / @Version.
    id               BIGINT        GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    -- Stable public id of the event: consumers de-duplicate on it (at-least-once => duplicates happen)
    event_id         UUID          NOT NULL,
    aggregate_type   VARCHAR(50)   NOT NULL,
    -- Becomes the Kafka message key, so all events of one aggregate land in one partition, in order
    aggregate_id     UUID          NOT NULL,
    event_type       VARCHAR(100)  NOT NULL,
    payload          JSONB         NOT NULL,
    occurred_at      TIMESTAMPTZ   NOT NULL,
    -- Delivery bookkeeping, written only by the relay
    attempts         INTEGER       NOT NULL DEFAULT 0,
    next_attempt_at  TIMESTAMPTZ   NOT NULL DEFAULT now(),
    last_error       TEXT,
    published_at     TIMESTAMPTZ,
    -- "Parked" after too many failures: needs a human; stops blocking later events of its aggregate
    dead_at          TIMESTAMPTZ,

    CONSTRAINT uq_outbox_events_event_id  UNIQUE (event_id),
    CONSTRAINT ck_outbox_events_attempts  CHECK (attempts >= 0),
    CONSTRAINT ck_outbox_events_final     CHECK (published_at IS NULL OR dead_at IS NULL)
);

-- Partial indexes over the (normally tiny) pending set, however large the table grows:
-- 1) the relay's scan in publishing order
CREATE INDEX idx_outbox_pending           ON outbox_events (id)
    WHERE published_at IS NULL AND dead_at IS NULL;
-- 2) "is there an older pending event of the same aggregate?" (per-aggregate ordering check)
CREATE INDEX idx_outbox_pending_aggregate ON outbox_events (aggregate_type, aggregate_id, id)
    WHERE published_at IS NULL AND dead_at IS NULL;
-- 3) the retention job deleting old published rows
CREATE INDEX idx_outbox_published_at      ON outbox_events (published_at)
    WHERE published_at IS NOT NULL;
