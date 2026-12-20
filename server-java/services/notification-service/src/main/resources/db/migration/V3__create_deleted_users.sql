-- V3: Tombstones of deleted accounts.
--
-- When a user deletes their account (core-service announces "user.deleted.v1"), their notifications
-- are deleted and they are no longer named as the actor of anyone else's. Comment and match events
-- travel on other topics, so one written before the deletion can still be read after it: the row
-- left here (only the id, no personal data) stops it from notifying, or naming, the erased user.

CREATE TABLE deleted_users (
    user_id     UUID          PRIMARY KEY,
    deleted_at  TIMESTAMPTZ   NOT NULL
);

-- "Clear this actor from everyone's notifications" without scanning the table
CREATE INDEX idx_notifications_actor ON notifications (actor_id) WHERE actor_id IS NOT NULL;
