-- Per-chat ordering must not scan all other chats as backlog grows.
CREATE INDEX inbox_chat_pending ON inbox(chat_id,received_at) WHERE state='PENDING';
CREATE INDEX inbox_pending_order ON inbox(received_at) WHERE state='PENDING';
CREATE INDEX request_source_message ON request_sources(message_id,request_id);
-- Key cleanup checks are bounded lookups, never full scans of retained history.
CREATE INDEX message_payload_key ON messages(payload_key) WHERE payload_key IS NOT NULL;
CREATE INDEX revision_payload_key ON revisions(payload_key);
CREATE INDEX delivery_payload_key ON deliveries(payload_key);
CREATE INDEX delivery_chat_state ON deliveries(chat_id,state,created_at);
CREATE INDEX rate_chat_time ON rate_reservations(chat_id,reserved_at);
