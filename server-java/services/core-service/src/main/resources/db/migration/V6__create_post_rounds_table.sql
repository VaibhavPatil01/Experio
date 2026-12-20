-- V6: Interview rounds of a post, ordered by position.

CREATE TABLE post_rounds (
     id                   UUID          PRIMARY KEY,
     post_id              UUID          NOT NULL,
     position             SMALLINT      NOT NULL,
     round_type           VARCHAR(30)   NOT NULL,
     duration             VARCHAR(20),
     difficulty           VARCHAR(10),
     topics_covered       TEXT[]        NOT NULL DEFAULT '{}',
     questions_asked      TEXT[]        NOT NULL DEFAULT '{}',
     experience_and_tips  TEXT          NOT NULL,
     is_most_important    BOOLEAN       NOT NULL DEFAULT FALSE,

     CONSTRAINT fk_post_rounds_post     FOREIGN KEY (post_id) REFERENCES posts (id) ON DELETE CASCADE,
     CONSTRAINT uq_post_rounds_position UNIQUE (post_id, position) DEFERRABLE INITIALLY DEFERRED,
     CONSTRAINT ck_post_rounds_type     CHECK (round_type IN (
                                                              'ONLINE_ASSESSMENT', 'TECHNICAL_INTERVIEW', 'HR_INTERVIEW', 'MANAGERIAL_ROUND', 'SYSTEM_DESIGN_ROUND')),
     CONSTRAINT ck_post_rounds_difficulty CHECK (difficulty IN ('EASY', 'MEDIUM', 'HARD')),
     CONSTRAINT ck_post_rounds_position   CHECK (position >= 0)
);
