-- V7: Votes and bookmarks on posts.
-- One vote / one bookmark per (user, post) is enforced by composite primary keys.

CREATE TABLE post_votes (
    post_id     UUID          NOT NULL,
    user_id     UUID          NOT NULL,
    value       SMALLINT      NOT NULL,
    created_at  TIMESTAMPTZ   NOT NULL DEFAULT now(),
    updated_at  TIMESTAMPTZ   NOT NULL DEFAULT now(),

    CONSTRAINT pk_post_votes       PRIMARY KEY (post_id, user_id),
    CONSTRAINT fk_post_votes_post  FOREIGN KEY (post_id) REFERENCES posts (id) ON DELETE CASCADE,
    CONSTRAINT fk_post_votes_user  FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE,
    CONSTRAINT ck_post_votes_value CHECK (value IN (-1, 1))
);

-- PK (post_id, user_id) serves "votes of a post"; this serves "votes of a user" and the user FK cascade
CREATE INDEX idx_post_votes_user ON post_votes (user_id);

CREATE TABLE post_bookmarks (
    user_id     UUID          NOT NULL,
    post_id     UUID          NOT NULL,
    created_at  TIMESTAMPTZ   NOT NULL DEFAULT now(),

    CONSTRAINT pk_post_bookmarks      PRIMARY KEY (user_id, post_id),
    CONSTRAINT fk_post_bookmarks_user FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE,
    CONSTRAINT fk_post_bookmarks_post FOREIGN KEY (post_id) REFERENCES posts (id) ON DELETE CASCADE
);

-- PK (user_id, post_id) serves "my bookmarks"; this serves the post FK cascade
CREATE INDEX idx_post_bookmarks_post ON post_bookmarks (post_id);

-- Keeps posts.upvote_count / downvote_count equal to the rows in post_votes on EVERY write path:
-- application upserts, deletes, and cascades (e.g. a deleted user's votes disappear and the counts drop).
-- Runs in the same transaction as the vote change, so counts can never drift.
CREATE FUNCTION post_votes_maintain_counters() RETURNS trigger
LANGUAGE plpgsql AS $$
BEGIN
    IF TG_OP IN ('UPDATE', 'DELETE') THEN
        UPDATE posts
           SET upvote_count   = upvote_count   - CASE WHEN OLD.value =  1 THEN 1 ELSE 0 END,
               downvote_count = downvote_count - CASE WHEN OLD.value = -1 THEN 1 ELSE 0 END
         WHERE id = OLD.post_id;
    END IF;

    IF TG_OP IN ('INSERT', 'UPDATE') THEN
        UPDATE posts
           SET upvote_count   = upvote_count   + CASE WHEN NEW.value =  1 THEN 1 ELSE 0 END,
               downvote_count = downvote_count + CASE WHEN NEW.value = -1 THEN 1 ELSE 0 END
         WHERE id = NEW.post_id;
    END IF;

    RETURN NULL; -- AFTER trigger: return value is ignored
END;
$$;

CREATE TRIGGER trg_post_votes_counters
    AFTER INSERT OR DELETE OR UPDATE OF value ON post_votes
    FOR EACH ROW EXECUTE FUNCTION post_votes_maintain_counters();
