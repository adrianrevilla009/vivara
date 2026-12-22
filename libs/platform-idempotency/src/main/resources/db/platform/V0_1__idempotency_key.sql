-- One row per command a tenant ran with an Idempotency-Key.
CREATE TABLE idempotency_key (
  tenant_id   uuid        NOT NULL,
  key         text        NOT NULL,
  fingerprint text        NOT NULL,
  result      text        NOT NULL,
  created_at  timestamptz NOT NULL DEFAULT now(),
  PRIMARY KEY (tenant_id, key)
);
CREATE INDEX idempotency_key_age ON idempotency_key (tenant_id, created_at);
ALTER TABLE idempotency_key ENABLE ROW LEVEL SECURITY;
ALTER TABLE idempotency_key FORCE ROW LEVEL SECURITY;
CREATE POLICY tenant ON idempotency_key
  USING (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid);
