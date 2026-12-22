-- Foods for everybody belong to the platform (all zeros), and so does every row here.
CREATE TABLE run (
  id          uuid        PRIMARY KEY,
  tenant_id   uuid        NOT NULL,
  source      text        NOT NULL,
  state       text        NOT NULL,
  started_at  timestamptz NOT NULL,
  seen_at     timestamptz NOT NULL,
  finished_at timestamptz,
  read        bigint      NOT NULL DEFAULT 0,
  rejected    bigint      NOT NULL DEFAULT 0,
  sent        bigint      NOT NULL DEFAULT 0,
  failure     text
);
-- One load per source at a time, whatever the number of pods.
CREATE UNIQUE INDEX run_one_per_source ON run (source) WHERE state = 'RUNNING';

CREATE TABLE staged_food (
  source      text   NOT NULL,
  source_id   text   NOT NULL,
  tenant_id   uuid   NOT NULL,
  edition     bigint NOT NULL,
  content     text   NOT NULL,
  -- What the catalog got last; a food is sent again only when its content changed.
  sent        text,
  hash        text   GENERATED ALWAYS AS (md5(content)) STORED,
  PRIMARY KEY (source, source_id)
);
CREATE INDEX staged_food_unsent ON staged_food (source, source_id) WHERE sent IS DISTINCT FROM hash;

CREATE TABLE rejected (
  run_id    uuid   NOT NULL REFERENCES run ON DELETE CASCADE,
  position  bigint NOT NULL,
  tenant_id uuid   NOT NULL,
  source_id text   NOT NULL,
  defect    text   NOT NULL,
  PRIMARY KEY (run_id, position)
);

DO $$
DECLARE name text;
BEGIN
  FOREACH name IN ARRAY ARRAY['run', 'staged_food', 'rejected'] LOOP
    EXECUTE format('ALTER TABLE %I ENABLE ROW LEVEL SECURITY', name);
    EXECUTE format('ALTER TABLE %I FORCE ROW LEVEL SECURITY', name);
    EXECUTE format('CREATE POLICY tenant ON %I '
      'USING (tenant_id = nullif(current_setting(''app.tenant_id'', true), '''')::uuid)', name);
  END LOOP;
END $$;
