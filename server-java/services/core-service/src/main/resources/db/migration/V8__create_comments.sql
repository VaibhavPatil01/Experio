-- V8: Comments on posts (two levels: comment -> replies) and comment votes.
-- Deleting a comment is a SOFT delete (content erased, row kept) so reply threads stay intact.

CREATE TABLE comments (
    id                UUID          PRIMARY KEY,
    post_id           UUID          NOT NULL,
    author_id         UUID,
    parent_id         UUID,
    reply_to_user_id  UUID,
    content           TEXT,
    upvote_count      INTEGER       NOT NULL DEFAULT 0,
    downvote_count    INTEGER       NOT NULL DEFAULT 0,
    score             INTEGER       GENERATED ALWAYS AS (upvote_count - downvote_count) STORED,
    reply_count       INTEGER       NOT NULL DEFAULT 0,
    edited_at         TIMESTAMPTZ,
    deleted_at        TIMESTAMPTZ,
    created_at        TIMESTAMPTZ   NOT NULL DEFAULT now(),
    updated_at        TIMESTAMPTZ   NOT NULL DEFAULT now(),

    CONSTRAINT fk_comments_post          FOREIGN KEY (post_id)          REFERENCES posts (id)    ON DELETE CASCADE,
    CONSTRAINT fk_comments_author        FOREIGN KEY (author_id)        REFERENCES users (id)    ON DELETE SET NULL,
    CONSTRAINT fk_comments_parent        FOREIGN KEY (parent_id)        REFERENCES comments (id) ON DELETE CASCADE,
    CONSTRAINT fk_comments_reply_to_user FOREIGN KEY (reply_to_user_id) REFERENCES users (id)    ON DELETE SET NULL,
    CONSTRAINT ck_comments_not_own_parent       CHECK (parent_id <> id),
    -- A comment has text exactly when it is not deleted (deleting erases the text)
    CONSTRAINT ck_comments_content_iff_visible  CHECK ((deleted_at IS NULL) = (content IS NOT NULL)),
    CONSTRAINT ck_comments_content_length       CHECK (char_length(content) BETWEEN 1 AND 5000),
    CONSTRAINT ck_comments_counters_positive    CHECK (upvote_count >= 0 AND downvote_count >= 0 AND reply_count >= 0)
);

-- Partial indexes: each covers only the rows its query reads, so they stay small
CREATE INDEX idx_comments_top_level ON comments (post_id, created_at DESC, id DESC) WHERE parent_id IS NULL;
CREATE INDEX idx_comments_replies   ON comments (parent_id, created_at, id)         WHERE parent_id IS NOT NULL;
-- Plain indexes for foreign-key cascades (post / user deletion)
CREATE INDEX idx_comments_post         ON comments (post_id);
CREATE INDEX idx_comments_author       ON comments (author_id);
CREATE INDEX idx_comments_reply_to_user ON comments (reply_to_user_id);

CREATE TABLE comment_votes (
    comment_id  UUID          NOT NULL,
    user_id     UUID          NOT NULL,
    value       SMALLINT      NOT NULL,
    created_at  TIMESTAMPTZ   NOT NULL DEFAULT now(),
    updated_at  TIMESTAMPTZ   NOT NULL DEFAULT now(),

    CONSTRAINT pk_comment_votes         PRIMARY KEY (comment_id, user_id),
    CONSTRAINT fk_comment_votes_comment FOREIGN KEY (comment_id) REFERENCES comments (id) ON DELETE CASCADE,
    CONSTRAINT fk_comment_votes_user    FOREIGN KEY (user_id)    REFERENCES users (id)    ON DELETE CASCADE,
    CONSTRAINT ck_comment_votes_value   CHECK (value IN (-1, 1))
);

CREATE INDEX idx_comment_votes_user ON comment_votes (user_id);

-- ---------------------------------------------------------------------------------------------
-- Thread shape: replies are one level deep and belong to the same post as their parent.
-- The application enforces this too (with friendly errors); the trigger is the last line of defence.
-- ---------------------------------------------------------------------------------------------
CREATE FUNCTION comments_enforce_thread() RETURNS trigger
LANGUAGE plpgsql AS $$
DECLARE
    parent_post   UUID;
    parent_parent UUID;
BEGIN
    IF NEW.parent_id IS NOT NULL THEN
        SELECT post_id, parent_id INTO parent_post, parent_parent FROM comments WHERE id = NEW.parent_id;
        IF parent_parent IS NOT NULL THEN
            RAISE EXCEPTION 'Replies can only be one level deep (comment %)', NEW.parent_id
                USING ERRCODE = 'check_violation';
        END IF;
        IF parent_post IS DISTINCT FROM NEW.post_id THEN
            RAISE EXCEPTION 'A reply must belong to the same post as its parent (comment %)', NEW.parent_id
                USING ERRCODE = 'check_violation';
        END IF;
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_comments_thread
    BEFORE INSERT OR UPDATE OF parent_id, post_id ON comments
    FOR EACH ROW EXECUTE FUNCTION comments_enforce_thread();

-- ---------------------------------------------------------------------------------------------
-- posts.comment_count and comments.reply_count count VISIBLE (not deleted) comments.
-- "UPDATE OF deleted_at" fires whenever the column is in the SET list, even if unchanged,
-- so the function compares OLD and NEW instead of assuming a change.
-- ---------------------------------------------------------------------------------------------
CREATE FUNCTION comments_maintain_counts() RETURNS trigger
LANGUAGE plpgsql AS $$
DECLARE
    delta         INTEGER := 0;
    target_post   UUID;
    target_parent UUID;
BEGIN
    IF TG_OP = 'INSERT' THEN
        IF NEW.deleted_at IS NULL THEN delta := 1; END IF;
        target_post := NEW.post_id;
        target_parent := NEW.parent_id;
    ELSIF TG_OP = 'DELETE' THEN
        IF OLD.deleted_at IS NULL THEN delta := -1; END IF;
        target_post := OLD.post_id;
        target_parent := OLD.parent_id;
    ELSE
        IF OLD.deleted_at IS NULL AND NEW.deleted_at IS NOT NULL THEN delta := -1;
        ELSIF OLD.deleted_at IS NOT NULL AND NEW.deleted_at IS NULL THEN delta := 1;
        END IF;
        target_post := NEW.post_id;
        target_parent := NEW.parent_id;
    END IF;

    IF delta <> 0 THEN
        UPDATE posts SET comment_count = comment_count + delta WHERE id = target_post;
        IF target_parent IS NOT NULL THEN
            UPDATE comments SET reply_count = reply_count + delta WHERE id = target_parent;
        END IF;
    END IF;

    RETURN NULL;
END;
$$;

CREATE TRIGGER trg_comments_counts
    AFTER INSERT OR DELETE OR UPDATE OF deleted_at ON comments
    FOR EACH ROW EXECUTE FUNCTION comments_maintain_counts();

-- Same pattern as post votes (V7)
CREATE FUNCTION comment_votes_maintain_counters() RETURNS trigger
LANGUAGE plpgsql AS $$
BEGIN
    IF TG_OP IN ('UPDATE', 'DELETE') THEN
        UPDATE comments
           SET upvote_count   = upvote_count   - CASE WHEN OLD.value =  1 THEN 1 ELSE 0 END,
               downvote_count = downvote_count - CASE WHEN OLD.value = -1 THEN 1 ELSE 0 END
         WHERE id = OLD.comment_id;
    END IF;

    IF TG_OP IN ('INSERT', 'UPDATE') THEN
        UPDATE comments
           SET upvote_count   = upvote_count   + CASE WHEN NEW.value =  1 THEN 1 ELSE 0 END,
               downvote_count = downvote_count + CASE WHEN NEW.value = -1 THEN 1 ELSE 0 END
         WHERE id = NEW.comment_id;
    END IF;

    RETURN NULL;
END;
$$;

CREATE TRIGGER trg_comment_votes_counters
    AFTER INSERT OR DELETE OR UPDATE OF value ON comment_votes
    FOR EACH ROW EXECUTE FUNCTION comment_votes_maintain_counters();
