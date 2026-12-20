-- V3: Tombstones of deleted accounts.
--
-- core-service owns users; when one deletes their account it announces "user.deleted.v1" and this
-- service erases what it keeps about them. The row left behind holds only the id (no personal data)
-- and closes two gaps:
--   * the user's access token stays valid for up to 15 minutes, so without it a new chat or resume
--     analysis could be started right after the erase and the data would come back;
--   * the user's posts are on another topic than the deletion, so an older post event read late
--     could write the author id back into the search index.

CREATE TABLE deleted_users (
    user_id     UUID          PRIMARY KEY,
    deleted_at  TIMESTAMPTZ   NOT NULL
);
