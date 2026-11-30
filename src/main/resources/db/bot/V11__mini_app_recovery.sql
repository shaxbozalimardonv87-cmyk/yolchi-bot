CREATE TABLE mini_app_recovery_jobs (
  id bigserial PRIMARY KEY,
  actor bigint NOT NULL,
  status_message_id bigint,
  status_delivery_id uuid REFERENCES deliveries(id) ON DELETE SET NULL,
  state text NOT NULL DEFAULT 'PENDING' CHECK(state IN ('PENDING','RUNNING','DONE')),
  created_at timestamptz NOT NULL DEFAULT now(),
  attempted_at timestamptz,
  completed_at timestamptz,
  attempts integer NOT NULL DEFAULT 0,
  last_error text,
  result_url text
);
CREATE UNIQUE INDEX mini_app_single_recovery ON mini_app_recovery_jobs ((true)) WHERE state IN ('PENDING','RUNNING');
