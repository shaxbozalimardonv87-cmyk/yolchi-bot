-- Retain the longest replay window if the same signature already has several spellings.
INSERT INTO auth_replays (hash, expires_at)
SELECT lower(hash), max(expires_at)
FROM auth_replays
WHERE hash <> lower(hash)
GROUP BY lower(hash)
ON CONFLICT (hash) DO UPDATE
SET expires_at = greatest(auth_replays.expires_at, excluded.expires_at);

DELETE FROM auth_replays WHERE hash <> lower(hash);
ALTER TABLE auth_replays ADD CONSTRAINT canonical_auth_replay CHECK (hash = lower(hash));
