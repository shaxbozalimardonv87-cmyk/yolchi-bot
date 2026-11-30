CREATE TABLE gemini_learning_examples (
  message_id uuid NOT NULL REFERENCES messages(id) ON DELETE CASCADE,
  revision bigint NOT NULL,
  category text NOT NULL CHECK (category IN ('CUSTOMER_REQUEST','DRIVER_OFFER','ADVERTISEMENT','OTHER')),
  signature text NOT NULL,
  sender_fingerprint text NOT NULL,
  source_fingerprint text NOT NULL,
  created_at timestamptz NOT NULL DEFAULT now(),
  PRIMARY KEY(message_id,revision)
);
CREATE INDEX gemini_learning_signature ON gemini_learning_examples(signature, created_at);
