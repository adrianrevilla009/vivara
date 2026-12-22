CREATE TABLE item (
  id            uuid        PRIMARY KEY,
  tenant_id     uuid        NOT NULL,
  name          text        NOT NULL,
  registered_at timestamptz NOT NULL
);
ALTER TABLE item ENABLE ROW LEVEL SECURITY;
ALTER TABLE item FORCE ROW LEVEL SECURITY;
CREATE POLICY tenant ON item
  USING (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid);

-- Read model of the item list, built from ItemRegistered events.
CREATE TABLE item_view (
  tenant_id     uuid        NOT NULL,
  id            uuid        NOT NULL,
  name          text        NOT NULL,
  registered_at timestamptz NOT NULL,
  PRIMARY KEY (tenant_id, id)
);
ALTER TABLE item_view ENABLE ROW LEVEL SECURITY;
ALTER TABLE item_view FORCE ROW LEVEL SECURITY;
CREATE POLICY tenant ON item_view
  USING (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid);
