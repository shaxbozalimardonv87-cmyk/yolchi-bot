-- Synthetic-only PoC storage. Logical deletion is NOT proof of WAL/backup erasure (G04).
CREATE TABLE poc_runs (
  id uuid PRIMARY KEY, broker text NOT NULL, started_at timestamptz NOT NULL DEFAULT now()
);
CREATE TABLE poc_monitoring_periods (
  run_id uuid NOT NULL REFERENCES poc_runs, chat_id bigint NOT NULL,
  started_at timestamptz NOT NULL, ended_at timestamptz,
  PRIMARY KEY (run_id, chat_id, started_at), CHECK (ended_at IS NULL OR ended_at >= started_at)
);
CREATE UNIQUE INDEX one_open_period ON poc_monitoring_periods(run_id,chat_id) WHERE ended_at IS NULL;
CREATE TABLE poc_events (
  id uuid PRIMARY KEY, run_id uuid NOT NULL REFERENCES poc_runs,
  chat_id bigint NOT NULL, observed_seq bigint NOT NULL CHECK (observed_seq > 0),
  message_id bigint NOT NULL, revision integer NOT NULL, sender_id bigint,
  sent_at timestamptz NOT NULL, received_at timestamptz NOT NULL,
  payload text, confirmed boolean NOT NULL DEFAULT false,
  processed boolean NOT NULL DEFAULT false, category text,
  request_id uuid, terminal_at timestamptz,
  UNIQUE(run_id,chat_id,observed_seq), UNIQUE(run_id,chat_id,message_id,revision)
);
CREATE INDEX unprocessed_events ON poc_events(run_id) WHERE NOT processed;
CREATE INDEX unconfirmed_events ON poc_events(run_id,chat_id,observed_seq) WHERE NOT confirmed;
CREATE TABLE poc_requests (
  id uuid PRIMARY KEY, run_id uuid NOT NULL REFERENCES poc_runs, sender_id bigint,
  fingerprint text NOT NULL, first_sent_at timestamptz NOT NULL,
  original_text text NOT NULL, route_key text NOT NULL, destination_id bigint NOT NULL
);
CREATE INDEX dedup_candidates ON poc_requests(run_id,sender_id,fingerprint,first_sent_at);
ALTER TABLE poc_events ADD FOREIGN KEY (request_id) REFERENCES poc_requests(id);
CREATE TABLE poc_deliveries (
  id uuid PRIMARY KEY, request_id uuid NOT NULL REFERENCES poc_requests,
  destination_id bigint NOT NULL, state text NOT NULL DEFAULT 'PENDING',
  UNIQUE(request_id,destination_id)
);
CREATE TABLE poc_reviews (
  event_id uuid PRIMARY KEY REFERENCES poc_events, state text NOT NULL DEFAULT 'PENDING'
);
