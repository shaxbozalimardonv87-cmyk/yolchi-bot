CREATE TABLE gemini_review_jobs (
 message_id uuid NOT NULL REFERENCES messages(id),
 revision bigint NOT NULL,
 state text NOT NULL DEFAULT 'PENDING' CHECK (state IN ('PENDING','PROCESSING','DONE','FALLBACK')),
 created_at timestamptz NOT NULL DEFAULT now(),
 attempted_at timestamptz,
 completed_at timestamptz,
 outcome text,
 PRIMARY KEY(message_id,revision)
);
CREATE INDEX gemini_review_pending ON gemini_review_jobs(state,created_at);
