ALTER TABLE sources ADD COLUMN media_count bigint NOT NULL DEFAULT 0;
CREATE TABLE excluded_media(account_id bigint NOT NULL,chat_id bigint NOT NULL,message_id bigint NOT NULL,received_at timestamptz NOT NULL DEFAULT now(),PRIMARY KEY(account_id,chat_id,message_id));
CREATE INDEX message_received_time ON messages(received_at);
