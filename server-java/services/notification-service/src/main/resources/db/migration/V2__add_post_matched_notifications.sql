-- V2: "A new post matches your profile" notifications, from ai-service's post.matched.v1 events.
--
-- Additive only (a new allowed type, a new nullable column): running instances of the previous
-- version keep working against this schema during a rolling deployment.

ALTER TABLE notifications DROP CONSTRAINT ck_notifications_type;
ALTER TABLE notifications ADD CONSTRAINT ck_notifications_type
    CHECK (type IN ('POST_COMMENTED', 'COMMENT_REPLIED', 'POST_MATCHED'));

-- How well the post matches the recipient's profile (0 - 100), for the "82% match" badge.
-- Only POST_MATCHED notifications have one.
ALTER TABLE notifications ADD COLUMN match_percent SMALLINT;
ALTER TABLE notifications ADD CONSTRAINT ck_notifications_match_percent
    CHECK (match_percent BETWEEN 0 AND 100);
