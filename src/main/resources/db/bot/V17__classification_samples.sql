CREATE TABLE classification_samples (
  message_id uuid NOT NULL REFERENCES messages(id) ON DELETE CASCADE,
  revision bigint NOT NULL,
  predicted_category text NOT NULL CHECK (predicted_category IN ('DRIVER_OFFER','ADVERTISEMENT')),
  predicted_reason text,
  payload bytea NOT NULL,
  payload_key uuid NOT NULL UNIQUE,
  created_at timestamptz NOT NULL DEFAULT now(),
  expires_at timestamptz NOT NULL DEFAULT now() + interval '24 hours',
  PRIMARY KEY (message_id, revision)
);
CREATE INDEX classification_samples_expiry ON classification_samples(expires_at);
