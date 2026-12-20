-- V2: Resume analyses. One row = one analysis of one resume against one target (role, company, JD).
--
-- The table is also the job queue: a request only inserts a PENDING row, and a background worker
-- claims rows (SELECT ... FOR UPDATE SKIP LOCKED) and runs the slow Gemini call. A durable queue in
-- the database we already have: no extra infrastructure, and nothing is lost on a restart.

CREATE TABLE resume_analyses (
    id                 UUID          PRIMARY KEY,
    user_id            UUID          NOT NULL,
    status             VARCHAR(16)   NOT NULL,

    -- The resume itself is NOT stored (data minimization): only its text, needed to re-analyze it
    -- against another target without a new upload, and a hash to recognise the same file again.
    file_name          VARCHAR(255),
    resume_sha256      CHAR(64)      NOT NULL,
    resume_text        TEXT          NOT NULL,

    target_role        VARCHAR(100)  NOT NULL,
    target_company     VARCHAR(100),
    job_description    TEXT,
    -- SHA-256 over resume + target: the same request again can reuse a finished analysis
    input_fingerprint  CHAR(64)      NOT NULL,

    -- Result (COMPLETED) or why there is none (FAILED)
    report             JSONB,
    -- Posts the report cites (same shape as chat citations)
    cited_posts        JSONB         NOT NULL DEFAULT '[]',
    error_code         VARCHAR(40),

    -- Queue bookkeeping. attempts doubles as a fencing token: a worker may only save its result if
    -- the row still carries the attempt number it claimed (a slower, older attempt cannot overwrite).
    attempts           INTEGER       NOT NULL DEFAULT 0,
    lease_until        TIMESTAMPTZ,
    -- The Redis quota key that paid for this analysis, so a final failure can refund it
    quota_key          VARCHAR(200),

    model              VARCHAR(80),
    prompt_tokens      INTEGER,
    completion_tokens  INTEGER,
    created_at         TIMESTAMPTZ   NOT NULL,
    updated_at         TIMESTAMPTZ   NOT NULL,
    completed_at       TIMESTAMPTZ,

    CONSTRAINT ck_resume_analyses_status CHECK (status IN ('PENDING', 'PROCESSING', 'COMPLETED', 'FAILED'))
);

-- "My analyses", newest first (keyset)
CREATE INDEX idx_resume_analyses_user  ON resume_analyses (user_id, created_at DESC, id DESC);
-- The worker's queue: only unfinished rows are indexed, so it stays tiny however large history grows
CREATE INDEX idx_resume_analyses_queue ON resume_analyses (created_at) WHERE status IN ('PENDING', 'PROCESSING');
-- "Did I already analyze exactly this?"
CREATE INDEX idx_resume_analyses_input ON resume_analyses (user_id, input_fingerprint, created_at DESC);
-- At most one unfinished analysis per identical input: two simultaneous identical uploads (a double
-- click) cannot both start a job; the database decides, not a check-then-insert race in the code
CREATE UNIQUE INDEX uq_resume_analyses_in_flight ON resume_analyses (user_id, input_fingerprint)
    WHERE status IN ('PENDING', 'PROCESSING');
