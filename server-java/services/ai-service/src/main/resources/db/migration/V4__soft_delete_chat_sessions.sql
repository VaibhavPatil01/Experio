-- V4: Deleting a conversation moves it to the bin first: it can be restored for 30 days, then a
-- daily job deletes it for good (with its messages). Deleting the account still erases everything at once.

ALTER TABLE chat_sessions ADD COLUMN deleted_at TIMESTAMPTZ;

-- "My conversations" lists only live ones: the index covers exactly those rows
DROP INDEX idx_chat_sessions_user;
CREATE INDEX idx_chat_sessions_user ON chat_sessions (user_id, pinned DESC, updated_at DESC, id DESC)
    WHERE deleted_at IS NULL;

-- The purge job looks for old deleted ones
CREATE INDEX idx_chat_sessions_deleted ON chat_sessions (deleted_at) WHERE deleted_at IS NOT NULL;
