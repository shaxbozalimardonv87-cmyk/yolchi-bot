CREATE INDEX request_source_times ON poc_events(request_id,sent_at) WHERE request_id IS NOT NULL;
