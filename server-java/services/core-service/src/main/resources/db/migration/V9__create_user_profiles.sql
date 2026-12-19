-- V9: User profiles, one row per user (1:1, shares the user's primary key).
--
-- Simple fields are columns; short string lists are TEXT[]; the repeating sections (education,
-- work experience, ...) are JSONB arrays. Those sections are always read and written together with
-- the profile and never queried on their own, so a document column fits better than six child tables.

CREATE TABLE user_profiles (
    user_id              UUID          PRIMARY KEY,
    headline             VARCHAR(150),
    about                TEXT,
    location             VARCHAR(100),
    phone                VARCHAR(20),
    experience_months    SMALLINT      NOT NULL DEFAULT 0,
    skills               TEXT[]        NOT NULL DEFAULT '{}',
    preferred_roles      TEXT[]        NOT NULL DEFAULT '{}',
    preferred_locations  TEXT[]        NOT NULL DEFAULT '{}',
    social_links         TEXT[]        NOT NULL DEFAULT '{}',
    education            JSONB         NOT NULL DEFAULT '[]',
    work_experience      JSONB         NOT NULL DEFAULT '[]',
    certifications       JSONB         NOT NULL DEFAULT '[]',
    projects             JSONB         NOT NULL DEFAULT '[]',
    awards               JSONB         NOT NULL DEFAULT '[]',
    languages            JSONB         NOT NULL DEFAULT '[]',
    created_at           TIMESTAMPTZ   NOT NULL DEFAULT now(),
    updated_at           TIMESTAMPTZ   NOT NULL DEFAULT now(),
    version              BIGINT        NOT NULL DEFAULT 0,

    -- Deleting the account deletes the profile (personal data, nothing worth keeping)
    CONSTRAINT fk_user_profiles_user        FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE,
    CONSTRAINT ck_user_profiles_about       CHECK (char_length(about) <= 2000),
    CONSTRAINT ck_user_profiles_experience  CHECK (experience_months BETWEEN 0 AND 611),
    -- The application validates the shape of each entry; the database at least guarantees arrays
    CONSTRAINT ck_user_profiles_json_arrays CHECK (
        jsonb_typeof(education) = 'array' AND jsonb_typeof(work_experience) = 'array' AND
        jsonb_typeof(certifications) = 'array' AND jsonb_typeof(projects) = 'array' AND
        jsonb_typeof(awards) = 'array' AND jsonb_typeof(languages) = 'array')
);

-- Every user has exactly one profile: new users get theirs at registration, existing users here.
INSERT INTO user_profiles (user_id)
SELECT id FROM users;
