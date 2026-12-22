CREATE TABLE IF NOT EXISTS case_run (
  id uuid PRIMARY KEY, script text NOT NULL, started bigint NOT NULL,
  reset_ms bigint, next_due bigint, last_seq int NOT NULL DEFAULT 0,
  status text NOT NULL, snapshot text NOT NULL
);
CREATE INDEX IF NOT EXISTS due_runs ON case_run(next_due) WHERE next_due IS NOT NULL;
CREATE TABLE IF NOT EXISTS run_event (
  event_id uuid PRIMARY KEY, run_id uuid REFERENCES case_run NOT NULL,
  seq int NOT NULL, occurred_ms bigint NOT NULL, recorded_at timestamptz DEFAULT now(),
  payload text NOT NULL, published_at timestamptz, UNIQUE(run_id,seq)
);
CREATE TABLE IF NOT EXISTS command_receipt (
  id uuid PRIMARY KEY, request_key text NOT NULL, code int, response text
);
CREATE INDEX IF NOT EXISTS unpublished_events ON run_event(recorded_at, run_id, seq)
    WHERE published_at IS NULL;
CREATE TABLE IF NOT EXISTS case_archive (
  run_id uuid PRIMARY KEY REFERENCES case_run,
  last_seq int NOT NULL,
  outcome text NOT NULL,
  closed_ms bigint NOT NULL
);
CREATE INDEX IF NOT EXISTS archive_order ON case_archive(closed_ms DESC);
