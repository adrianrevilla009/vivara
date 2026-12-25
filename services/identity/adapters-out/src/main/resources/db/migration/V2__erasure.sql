-- People who deleted their account. The id stays, and nothing else about them: after a restore
-- from a backup they have to be forgotten again.
CREATE TABLE erasure (
  id           uuid        PRIMARY KEY,
  tenant_id    uuid        NOT NULL,
  person_id    uuid        NOT NULL UNIQUE,
  requested_at timestamptz NOT NULL,
  round        int         NOT NULL,
  asked_at     timestamptz NOT NULL,
  answered     text[]      NOT NULL DEFAULT '{}',
  finished_at  timestamptz
);
CREATE INDEX erasure_open ON erasure (requested_at) WHERE finished_at IS NULL;
ALTER TABLE erasure ENABLE ROW LEVEL SECURITY;
ALTER TABLE erasure FORCE ROW LEVEL SECURITY;
CREATE POLICY person ON erasure USING (person_id = nullif(current_setting('app.person_id', true), '')::uuid);
CREATE POLICY scheduler ON erasure FOR SELECT USING (current_setting('app.all_tenants', true) = 'on');

SELECT allow_whole_person('person', 'person_id');
SELECT allow_whole_person('decision', 'person_id');

-- Decisions are kept as proof for as long as there is somebody they are about.
CREATE OR REPLACE FUNCTION refuse_change() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
  IF TG_OP = 'DELETE' AND current_setting('app.whole_person', true) = 'on' THEN
    RETURN NULL;
  END IF;
  RAISE EXCEPTION 'decisions are append only';
END $$;
