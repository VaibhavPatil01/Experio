-- V4: Companies referenced by posts.
-- Names are de-duplicated through a URL-friendly slug ("Google India" -> "google-india").

CREATE TABLE companies (
       id          UUID          PRIMARY KEY,
       name        VARCHAR(150)  NOT NULL,
       slug        VARCHAR(160)  NOT NULL,
       created_at  TIMESTAMPTZ   NOT NULL DEFAULT now(),

       CONSTRAINT uq_companies_slug        UNIQUE (slug),
       CONSTRAINT ck_companies_slug_format CHECK (slug ~ '^[a-z0-9]+(-[a-z0-9]+)*$')
);
