-- V12: Google / GitHub accounts linked to Experio users ("Sign in with ...").
--
-- Keyed by the provider's own user id (subject), never by email: an email can change at the provider
-- or be reused, the subject stays. One Experio user may have both a Google and a GitHub identity.

CREATE TABLE user_identities (
    provider    VARCHAR(20)   NOT NULL,
    subject     VARCHAR(255)  NOT NULL,
    user_id     UUID          NOT NULL,
    created_at  TIMESTAMPTZ   NOT NULL DEFAULT now(),

    CONSTRAINT pk_user_identities          PRIMARY KEY (provider, subject),
    -- Deleting the account removes its links too
    CONSTRAINT fk_user_identities_user     FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE,
    CONSTRAINT ck_user_identities_provider CHECK (provider IN ('google', 'github'))
);

CREATE INDEX idx_user_identities_user ON user_identities (user_id);
