-- Keys of programs. The secret is in Keycloak only.
CREATE TABLE api_key (
  tenant_id  uuid        NOT NULL,
  id         uuid        NOT NULL,
  name       text        NOT NULL,
  grants     text[]      NOT NULL,
  created_at timestamptz NOT NULL,
  PRIMARY KEY (tenant_id, id)
);

-- Tenants that are suspended: their keys open nothing, they get no new ones, and their webhooks wait.
CREATE TABLE at_rest (
  tenant_id uuid PRIMARY KEY
);

CREATE TABLE webhook (
  tenant_id     uuid        NOT NULL,
  id            uuid        NOT NULL,
  address       text        NOT NULL,
  topics        text[]      NOT NULL,
  -- Needed for every message, so it cannot be a hash.
  secret        text        NOT NULL,
  created_at    timestamptz NOT NULL,
  failing_since timestamptz,
  is_off        boolean     NOT NULL DEFAULT false,
  PRIMARY KEY (tenant_id, id)
);

CREATE TABLE delivery (
  tenant_id  uuid        NOT NULL,
  id         uuid        NOT NULL,
  webhook_id uuid        NOT NULL,
  event_id   uuid        NOT NULL,
  topic      text        NOT NULL,
  body       text        NOT NULL,
  -- Whom the body names, for the day they want to be forgotten.
  people     uuid[]      NOT NULL,
  created_at timestamptz NOT NULL,
  next_at    timestamptz NOT NULL,
  state      text        NOT NULL,
  attempts   int         NOT NULL DEFAULT 0,
  outcome    text,
  PRIMARY KEY (tenant_id, id),
  FOREIGN KEY (tenant_id, webhook_id) REFERENCES webhook (tenant_id, id) ON DELETE CASCADE
);
CREATE INDEX delivery_due ON delivery (next_at) WHERE state = 'PENDING';
CREATE INDEX delivery_of_webhook ON delivery (tenant_id, webhook_id, id DESC);
CREATE INDEX delivery_old ON delivery (created_at);
CREATE INDEX delivery_people ON delivery USING gin (people);

DO $$
DECLARE name text;
BEGIN
  FOREACH name IN ARRAY ARRAY['api_key', 'at_rest', 'webhook', 'delivery'] LOOP
    EXECUTE format('ALTER TABLE %I ENABLE ROW LEVEL SECURITY', name);
    EXECUTE format('ALTER TABLE %I FORCE ROW LEVEL SECURITY', name);
    EXECUTE format('CREATE POLICY tenant ON %I
      USING (tenant_id = nullif(current_setting(''app.tenant_id'', true), '''')::uuid)', name);
  END LOOP;
END $$;
CREATE POLICY every_tenant ON at_rest FOR SELECT USING (current_setting('app.all_tenants', true) = 'on');
CREATE POLICY every_tenant ON webhook FOR SELECT USING (current_setting('app.all_tenants', true) = 'on');
CREATE POLICY every_tenant ON delivery FOR SELECT USING (current_setting('app.all_tenants', true) = 'on');
CREATE POLICY whole_person ON delivery USING (current_setting('app.whole_person', true) = 'on'
  AND nullif(current_setting('app.person_id', true), '')::uuid = ANY (people));
