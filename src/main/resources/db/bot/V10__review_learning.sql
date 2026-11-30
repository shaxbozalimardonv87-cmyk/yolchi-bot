CREATE TABLE review_examples (
  id bigserial PRIMARY KEY,
  message_id uuid NOT NULL REFERENCES messages(id) ON DELETE CASCADE,
  revision bigint NOT NULL,
  category text NOT NULL CHECK (category IN ('CUSTOMER_REQUEST','DRIVER_OFFER','ADVERTISEMENT','OTHER')),
  signature text NOT NULL,
  features text NOT NULL,
  anchors text NOT NULL,
  actor bigint NOT NULL,
  created_at timestamptz NOT NULL DEFAULT now(),
  UNIQUE(message_id,revision)
);
CREATE INDEX review_examples_signature ON review_examples(signature);
