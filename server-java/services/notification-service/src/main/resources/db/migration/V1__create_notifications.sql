-- V1: Notifications and the consumer's de-duplication log.
--
-- This database belongs to notification-service alone (database per service). There are no foreign
-- keys to users, posts or comments: those live in core-service's database. The ids here are references
-- by value, kept consistent by events (eventual consistency), not by the database.

CREATE TABLE notifications (
    id               UUID          PRIMARY KEY,
    recipient_id     UUID          NOT NULL,
    type             VARCHAR(40)   NOT NULL,
    -- NULL when the actor must stay hidden (anonymous author) or is unknown
    actor_id         UUID,
    post_id          UUID          NOT NULL,
    comment_id       UUID,
    -- The event that produced this notification
    source_event_id  UUID          NOT NULL,
    read_at          TIMESTAMPTZ,
    -- When the thing happened (event time), not when we processed it: a late event still sorts correctly
    created_at       TIMESTAMPTZ   NOT NULL,

    CONSTRAINT ck_notifications_type CHECK (type IN ('POST_COMMENTED', 'COMMENT_REPLIED')),
    -- Second line of defense against duplicates: one notification per event and recipient
    CONSTRAINT uq_notifications_event_recipient UNIQUE (source_event_id, recipient_id)
);

-- "My notifications, newest first" with keyset pagination
CREATE INDEX idx_notifications_recipient ON notifications (recipient_id, created_at DESC, id DESC);
-- Unread badge count: only unread rows are indexed, so it stays small however old the inbox gets
CREATE INDEX idx_notifications_unread    ON notifications (recipient_id) WHERE read_at IS NULL;

-- Idempotent consumer ("inbox"): an event id is recorded in the same transaction as its effects.
-- At-least-once delivery means an event can arrive twice; the second time this insert finds the row
-- and the handler does nothing.
CREATE TABLE processed_events (
    event_id      UUID          PRIMARY KEY,
    event_type    VARCHAR(100)  NOT NULL,
    processed_at  TIMESTAMPTZ   NOT NULL DEFAULT now()
);
