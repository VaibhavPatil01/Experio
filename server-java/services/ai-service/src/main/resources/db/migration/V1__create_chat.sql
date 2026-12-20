-- V1: RAG chat. One session = one conversation of one user; messages belong to a session.
--
-- This database belongs to ai-service alone (database per service). user_id is a reference by value
-- to a user of core-service: there is no foreign key across services.

CREATE TABLE chat_sessions (
    id                  UUID          PRIMARY KEY,
    user_id             UUID          NOT NULL,
    -- NULL until the first message names it (the frontend shows "New chat")
    title               VARCHAR(120),
    pinned              BOOLEAN       NOT NULL DEFAULT false,
    -- Long-term memory: a running summary of everything up to message seq = summarized_through.
    -- Older messages are not sent to the model again; the summary stands in for them.
    summary             TEXT,
    summarized_through  BIGINT        NOT NULL DEFAULT 0,
    -- Usage per conversation (cost tracking); per day and user see the quota counters in Redis
    prompt_tokens       BIGINT        NOT NULL DEFAULT 0,
    completion_tokens   BIGINT        NOT NULL DEFAULT 0,
    created_at          TIMESTAMPTZ   NOT NULL,
    updated_at          TIMESTAMPTZ   NOT NULL
);

-- "My chats": pinned first, then most recently active, keyset-paginated
CREATE INDEX idx_chat_sessions_user ON chat_sessions (user_id, pinned DESC, updated_at DESC, id DESC);

CREATE TABLE chat_messages (
    id                 UUID          PRIMARY KEY,
    -- Deleting a conversation deletes its messages (a real delete: chats are personal data)
    session_id         UUID          NOT NULL REFERENCES chat_sessions (id) ON DELETE CASCADE,
    -- Strict order of messages. Timestamps can tie; an identity column never does.
    seq                BIGINT        GENERATED ALWAYS AS IDENTITY,
    role               VARCHAR(16)   NOT NULL,
    content            TEXT          NOT NULL,
    -- COMPLETED; STOPPED = the reader disconnected mid-answer; FAILED = the model failed mid-answer
    status             VARCHAR(16)   NOT NULL,
    -- Posts the answer cites: [{"number":1,"postId":"...","title":"...",...}]
    citations          JSONB         NOT NULL DEFAULT '[]',
    model              VARCHAR(80),
    prompt_tokens      INTEGER,
    completion_tokens  INTEGER,
    feedback           VARCHAR(16),
    created_at         TIMESTAMPTZ   NOT NULL,

    CONSTRAINT uq_chat_messages_seq   UNIQUE (seq),
    CONSTRAINT ck_chat_messages_role   CHECK (role IN ('USER', 'ASSISTANT')),
    CONSTRAINT ck_chat_messages_status CHECK (status IN ('COMPLETED', 'STOPPED', 'FAILED')),
    -- Only answers can be rated
    CONSTRAINT ck_chat_messages_feedback CHECK (
        feedback IS NULL OR (feedback IN ('LIKE', 'DISLIKE') AND role = 'ASSISTANT'))
);

-- A conversation's messages in order (history pages, prompt history, summarization)
CREATE INDEX idx_chat_messages_session ON chat_messages (session_id, seq);
