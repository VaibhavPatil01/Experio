-- V1: Core identity table.
-- Holds only authentication/identity data. Profile details live in user_profiles (later migration).

CREATE TABLE users (
       id                UUID          PRIMARY KEY,
       email             VARCHAR(254)  NOT NULL,
       password_hash     VARCHAR(255),
       display_name      VARCHAR(100)  NOT NULL,
       role              VARCHAR(20)   NOT NULL DEFAULT 'USER',
       email_verified_at TIMESTAMPTZ,
       created_at        TIMESTAMPTZ   NOT NULL DEFAULT now(),
       updated_at        TIMESTAMPTZ   NOT NULL DEFAULT now(),
       version           BIGINT        NOT NULL DEFAULT 0,

       CONSTRAINT uq_users_email           UNIQUE (email),
       CONSTRAINT ck_users_email_lowercase CHECK (email = lower(email)),
       CONSTRAINT ck_users_role            CHECK (role IN ('USER', 'ADMIN'))
);
