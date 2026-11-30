CREATE TABLE message_analysis(message_id uuid NOT NULL REFERENCES messages, revision bigint NOT NULL, analysis jsonb NOT NULL, PRIMARY KEY(message_id,revision));
CREATE TABLE delivery_routes(delivery_id uuid NOT NULL REFERENCES deliveries,route_id bigint NOT NULL REFERENCES routes,PRIMARY KEY(delivery_id,route_id));
CREATE INDEX route_delivery_lookup ON delivery_routes(route_id);
