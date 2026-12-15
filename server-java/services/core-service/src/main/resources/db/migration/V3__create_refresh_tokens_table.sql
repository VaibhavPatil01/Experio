-- V3: Refresh tokens for long-lived sessions.
-- Each login starts a "family"; every refresh rotates to a new token in the same family.
-- Presenting an already-rotated (revoked) token revokes the whole family (theft detection).

CREATE TABLE refresh_tokens (
                                id           UUID          PRIMARY KEY,
                                user_id      UUID          NOT NULL,
                                family_id    UUID          NOT NULL,
                                token_hash   VARCHAR(64)   NOT NULL,
                                expires_at   TIMESTAMPTZ   NOT NULL,
                                created_at   TIMESTAMPTZ   NOT NULL DEFAULT now(),
                                revoked_at   TIMESTAMPTZ,
                                replaced_by  UUID,

                                CONSTRAINT fk_refresh_tokens_user        FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE,
                                CONSTRAINT fk_refresh_tokens_replaced_by FOREIGN KEY (replaced_by) REFERENCES refresh_tokens (id) ON DELETE SET NULL,
                                CONSTRAINT uq_refresh_tokens_token_hash  UNIQUE (token_hash)
);

CREATE INDEX idx_refresh_tokens_user   ON refresh_tokens (user_id);
CREATE INDEX idx_refresh_tokens_family ON refresh_tokens (family_id);
