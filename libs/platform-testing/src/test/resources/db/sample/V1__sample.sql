CREATE TABLE sample (id int);
INSERT INTO sample VALUES (1);
CREATE TABLE outbox (
  id uuid, tenant_id uuid, aggregatetype text, aggregateid text, type text, payload bytea, traceparent text
);
