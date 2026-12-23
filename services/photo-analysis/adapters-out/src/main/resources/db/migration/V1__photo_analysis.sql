-- What somebody asked and what a model answered: health data, seen by the person only.
CREATE TABLE analysis (
  id          uuid        PRIMARY KEY,
  tenant_id   uuid        NOT NULL,
  person_id   uuid        NOT NULL,
  kind        text        NOT NULL,
  language    text        NOT NULL,
  sentence    text,
  after_id    uuid,
  fingerprint text        NOT NULL,
  asked_at    timestamptz NOT NULL,
  state       text        NOT NULL,
  why         text,
  read_at     timestamptz,
  -- Model, prompt, candidates and effort.
  reading     jsonb,
  -- What the person really ate, and when they said so.
  verdict     jsonb
);
CREATE INDEX analysis_answered ON analysis (tenant_id, person_id, fingerprint) WHERE state = 'READ';
CREATE INDEX analysis_old ON analysis (asked_at);

-- Questions that wait for a model.
CREATE TABLE job (
  analysis_id uuid        PRIMARY KEY REFERENCES analysis ON DELETE CASCADE,
  tenant_id   uuid        NOT NULL,
  person_id   uuid        NOT NULL,
  -- When it may be tried next; while somebody works on it, the end of their claim.
  next_at     timestamptz NOT NULL,
  attempts    int         NOT NULL DEFAULT 0
);
CREATE INDEX job_due ON job (next_at);

-- Exists only as long as its job.
CREATE TABLE photo (
  analysis_id uuid  PRIMARY KEY REFERENCES job ON DELETE CASCADE,
  tenant_id   uuid  NOT NULL,
  person_id   uuid  NOT NULL,
  jpeg        bytea NOT NULL
);

CREATE TABLE usage_day (
  tenant_id uuid NOT NULL,
  person_id uuid NOT NULL,
  day       date NOT NULL,
  used      int  NOT NULL,
  PRIMARY KEY (tenant_id, person_id, day)
);

CREATE TABLE usage_month (
  tenant_id uuid   NOT NULL,
  month     date   NOT NULL,
  used      int    NOT NULL,
  -- Millionths of a US dollar.
  spent     bigint NOT NULL,
  PRIMARY KEY (tenant_id, month)
);

CREATE TABLE tenant_plan (
  tenant_id  uuid        PRIMARY KEY,
  plan       text        NOT NULL,
  decided_at timestamptz NOT NULL
);

-- What people agreed to in the identity service; it holds in every tenant.
CREATE TABLE health_consent (
  person_id  uuid        PRIMARY KEY,
  tenant_id  uuid        NOT NULL,
  version    integer, -- of the text they agreed to; null after a no
  decided_at timestamptz NOT NULL
);

DO $$
DECLARE
  name text;
BEGIN
  FOREACH name IN ARRAY ARRAY['analysis', 'job', 'photo', 'usage_day', 'usage_month', 'tenant_plan', 'health_consent']
  LOOP
    EXECUTE format('ALTER TABLE %I ENABLE ROW LEVEL SECURITY', name);
    EXECUTE format('ALTER TABLE %I FORCE ROW LEVEL SECURITY', name);
  END LOOP;
  FOREACH name IN ARRAY ARRAY['analysis', 'job', 'photo', 'usage_day']
  LOOP
    EXECUTE format('CREATE POLICY owner ON %I USING (tenant_id = nullif(current_setting(''app.tenant_id'', true), '''')::uuid AND person_id = nullif(current_setting(''app.person_id'', true), '''')::uuid)', name);
  END LOOP;
  FOREACH name IN ARRAY ARRAY['usage_month', 'tenant_plan']
  LOOP
    EXECUTE format('CREATE POLICY tenant ON %I USING (tenant_id = nullif(current_setting(''app.tenant_id'', true), '''')::uuid)', name);
  END LOOP;
END $$;

-- The worker has to find what waits; it learns whose it is, not what it is about.
CREATE POLICY every_tenant ON job FOR SELECT USING (current_setting('app.all_tenants', true) = 'on');
-- The spending limit holds for all tenants together.
CREATE POLICY every_tenant ON usage_month FOR SELECT USING (current_setting('app.all_tenants', true) = 'on');
-- Nobody can read across tenants or change what is young: this only lets old rows go.
CREATE POLICY old ON analysis FOR DELETE
  USING (current_setting('app.all_tenants', true) = 'on' AND asked_at < now() - interval '90 days');
-- Who takes the consent back takes everything along, in every tenant.
CREATE POLICY farewell ON analysis FOR DELETE
  USING (person_id = nullif(current_setting('app.person_id', true), '')::uuid
    AND asked_at <= nullif(current_setting('app.remove_until', true), '')::timestamptz
    AND current_setting('app.tenant_id', true) = '00000000-0000-0000-0000-000000000000');

CREATE POLICY person ON health_consent FOR SELECT
  USING (person_id = nullif(current_setting('app.person_id', true), '')::uuid);
CREATE POLICY follow ON health_consent
  USING (person_id = nullif(current_setting('app.person_id', true), '')::uuid
    AND current_setting('app.tenant_id', true) = '00000000-0000-0000-0000-000000000000');
