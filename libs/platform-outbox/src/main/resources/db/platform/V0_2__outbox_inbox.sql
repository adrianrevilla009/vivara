-- Read by Debezium's outbox event router through the write-ahead log.
CREATE TABLE outbox (
  id            uuid  PRIMARY KEY,
  tenant_id     uuid  NOT NULL,
  aggregatetype text  NOT NULL,
  aggregateid   text  NOT NULL,
  type          text  NOT NULL,
  payload       bytea NOT NULL,
  traceparent   text
);
ALTER TABLE outbox ENABLE ROW LEVEL SECURITY;
ALTER TABLE outbox FORCE ROW LEVEL SECURITY;
CREATE POLICY tenant ON outbox
  USING (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid);

-- Rows are deleted in the transaction that inserts them; only inserts are events.
DO $$
BEGIN
  -- Deployed databases have it already: the replication slot is older than this
  -- table and can only be read if the publication is older still.
  IF NOT EXISTS (SELECT FROM pg_publication WHERE pubname = 'outbox') THEN
    CREATE PUBLICATION outbox WITH (publish = 'insert');
  END IF;
END
$$;
ALTER PUBLICATION outbox ADD TABLE outbox;

-- The change-data-capture role exists where Debezium runs, not in unit tests.
DO $$
BEGIN
  IF EXISTS (SELECT FROM pg_roles WHERE rolname = 'vivara_cdc') THEN
    GRANT SELECT ON outbox TO vivara_cdc;
  END IF;
END $$;

-- Event ids each consumer has handled.
CREATE TABLE inbox (
  consumer    text        NOT NULL,
  event_id    uuid        NOT NULL,
  tenant_id   uuid        NOT NULL,
  received_at timestamptz NOT NULL DEFAULT now(),
  PRIMARY KEY (tenant_id, consumer, event_id)
);
CREATE INDEX inbox_age ON inbox (tenant_id, received_at);
ALTER TABLE inbox ENABLE ROW LEVEL SECURITY;
ALTER TABLE inbox FORCE ROW LEVEL SECURITY;
CREATE POLICY tenant ON inbox
  USING (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid);
