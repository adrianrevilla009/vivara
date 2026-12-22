-- Health data, seen by its person only.
CREATE TABLE target (
  tenant_id  uuid   NOT NULL,
  person_id  uuid   NOT NULL,
  valid_from date   NOT NULL,
  revision   bigint NOT NULL,
  -- Null once removed; the row stays so that revisions never start again.
  nutrients  jsonb,
  PRIMARY KEY (tenant_id, person_id, valid_from)
);

-- Seen by who wrote it, or by the whole tenant when shared.
CREATE TABLE recipe (
  id          uuid          PRIMARY KEY,
  tenant_id   uuid          NOT NULL,
  author_id   uuid          NOT NULL,
  name        text          NOT NULL,
  portions    numeric(8, 3) NOT NULL,
  shared      boolean       NOT NULL,
  -- Foods with their amount and the nutrients they had; read and written as a whole.
  ingredients jsonb         NOT NULL
);
CREATE INDEX recipe_author ON recipe (tenant_id, author_id, id);
CREATE INDEX recipe_shared ON recipe (tenant_id, id) WHERE shared;

-- Of a DISH; its quantity is in portions and its nutrients are those of one.
ALTER TABLE diary_entry ADD COLUMN recipe_id uuid;

ALTER TABLE target ENABLE ROW LEVEL SECURITY;
ALTER TABLE target FORCE ROW LEVEL SECURITY;
CREATE POLICY owner ON target
  USING (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid
    AND person_id = nullif(current_setting('app.person_id', true), '')::uuid);

ALTER TABLE recipe ENABLE ROW LEVEL SECURITY;
ALTER TABLE recipe FORCE ROW LEVEL SECURITY;
CREATE POLICY read ON recipe FOR SELECT
  USING (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid
    AND (shared OR author_id = nullif(current_setting('app.person_id', true), '')::uuid));
CREATE POLICY write ON recipe FOR INSERT
  WITH CHECK (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid
    AND author_id = nullif(current_setting('app.person_id', true), '')::uuid);
-- The service checks the permission to withdraw a shared one. Nothing updates a recipe, so no policy allows it.
CREATE POLICY remove ON recipe FOR DELETE
  USING (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid
    AND (shared OR author_id = nullif(current_setting('app.person_id', true), '')::uuid));
