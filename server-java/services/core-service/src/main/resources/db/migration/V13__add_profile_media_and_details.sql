-- V13: Profile picture and resume files, private personal / job-search details, user search.

-- On users, next to display_name: every place that shows a name (feed, comments) already joins users
ALTER TABLE users ADD COLUMN avatar_url VARCHAR(500);

ALTER TABLE user_profiles
    -- Owner-only (never in the public profile or in events): date of birth, nationality, residency...
    ADD COLUMN personal_details  JSONB,
    -- Owner-only: current salary, notice period
    ADD COLUMN job_search        JSONB,
    ADD COLUMN resume_url        VARCHAR(500),
    ADD COLUMN resume_file_name  VARCHAR(255);

-- User search by name ("contains", case-insensitive). A trigram index makes LIKE '%text%' an index
-- lookup instead of a scan of every user. pg_trgm ships with PostgreSQL (contrib).
CREATE EXTENSION IF NOT EXISTS pg_trgm;
CREATE INDEX idx_users_display_name_trgm ON users USING GIN (lower(display_name) gin_trgm_ops);

-- "Top companies" and the company/role filter lists count posts per company and per role
CREATE INDEX idx_posts_role_company ON posts (role, company_id);
