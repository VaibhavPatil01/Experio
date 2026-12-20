-- V2: One-time tokens for email verification and password reset.
-- Only a SHA-256 hash of the token is stored; the raw token is sent to the user by email.

CREATE TABLE user_tokens (
     id          UUID          PRIMARY KEY,
     user_id     UUID          NOT NULL,
     purpose     VARCHAR(30)   NOT NULL,
     token_hash  VARCHAR(64)   NOT NULL,
     expires_at  TIMESTAMPTZ   NOT NULL,
     used_at     TIMESTAMPTZ,
     created_at  TIMESTAMPTZ   NOT NULL DEFAULT now(),

     CONSTRAINT fk_user_tokens_user       FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE,
     CONSTRAINT uq_user_tokens_token_hash UNIQUE (token_hash),
     CONSTRAINT ck_user_tokens_purpose    CHECK (purpose IN ('EMAIL_VERIFICATION', 'PASSWORD_RESET'))
);

CREATE INDEX idx_user_tokens_user_purpose ON user_tokens (user_id, purpose);
