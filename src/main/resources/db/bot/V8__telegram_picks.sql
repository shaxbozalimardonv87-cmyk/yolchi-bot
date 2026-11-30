CREATE TABLE telegram_picks (
  actor_id bigint NOT NULL,
  kind text NOT NULL CHECK (kind IN ('person', 'destination')),
  choice_id bigint NOT NULL,
  title text NOT NULL,
  username text,
  PRIMARY KEY (actor_id, kind)
);

ALTER TABLE team ADD COLUMN display_name text;
ALTER TABLE team ADD COLUMN username text;
INSERT INTO settings(key, value) VALUES ('fallback_title', '') ON CONFLICT DO NOTHING;
