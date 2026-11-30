ALTER TABLE sources
  ADD COLUMN access_error_kind text,
  ADD COLUMN access_error_code text,
  ADD COLUMN access_error_detail text,
  ADD COLUMN access_error_at timestamptz,
  ADD COLUMN access_failure_since timestamptz,
  ADD COLUMN access_failures integer NOT NULL DEFAULT 0,
  ADD COLUMN access_retry_at timestamptz;
