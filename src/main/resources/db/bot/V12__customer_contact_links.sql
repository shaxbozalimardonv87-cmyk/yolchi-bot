ALTER TABLE deliveries ADD COLUMN contact_url text, ADD COLUMN contact_fallback_url text;
-- Existing queued requests also receive their contact target; the sender rewrites legacy raw-ID headers.
UPDATE deliveries d SET
  contact_url=CASE WHEN m.username ~ '^@?[A-Za-z0-9_]{1,32}$' THEN 'https://t.me/'||ltrim(m.username,'@')
    WHEN m.sender_id>0 THEN 'tg://user?id='||m.sender_id::text
    WHEN m.source_link ~ '^https://t[.]me/[A-Za-z0-9_/?=&.-]+$' THEN m.source_link END,
  contact_fallback_url=CASE WHEN m.source_link ~ '^https://t[.]me/[A-Za-z0-9_/?=&.-]+$' THEN m.source_link END
FROM requests r JOIN messages m ON m.id=r.latest_message
WHERE d.request_id=r.id AND d.kind IN ('REQUEST','UPDATE');
