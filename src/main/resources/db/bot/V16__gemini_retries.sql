ALTER TABLE gemini_review_jobs ADD COLUMN attempts integer NOT NULL DEFAULT 0 CHECK (attempts >= 0);
ALTER TABLE gemini_review_jobs ADD COLUMN due_at timestamptz NOT NULL DEFAULT now();
CREATE INDEX gemini_review_due ON gemini_review_jobs(state,due_at,created_at);
