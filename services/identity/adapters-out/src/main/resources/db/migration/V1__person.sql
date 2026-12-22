-- Rows here belong to a person, not to a tenant: tenant_id is the platform's
-- (all zeros), and row-level security goes by app.person_id (ADR 0010).
CREATE TABLE person (
  person_id     uuid        PRIMARY KEY,
  tenant_id     uuid        NOT NULL,
  registered_at timestamptz NOT NULL DEFAULT now()
);

-- What people agreed to. Append only: it proves what held at any moment.
CREATE TABLE decision (
  id         uuid        PRIMARY KEY,
  -- Order of the decisions of one person; clocks and ids cannot tell two in the same millisecond apart.
  seq        bigint      GENERATED ALWAYS AS IDENTITY,
  tenant_id  uuid        NOT NULL,
  person_id  uuid        NOT NULL REFERENCES person,
  purpose    text        NOT NULL,
  version    int         NOT NULL,
  granted    boolean     NOT NULL,
  decided_at timestamptz NOT NULL
);
CREATE INDEX decision_person ON decision (person_id, purpose, seq DESC);

ALTER TABLE person ENABLE ROW LEVEL SECURITY;
ALTER TABLE person FORCE ROW LEVEL SECURITY;
ALTER TABLE decision ENABLE ROW LEVEL SECURITY;
ALTER TABLE decision FORCE ROW LEVEL SECURITY;
CREATE POLICY person ON person USING (person_id = nullif(current_setting('app.person_id', true), '')::uuid);
CREATE POLICY read ON decision FOR SELECT
  USING (person_id = nullif(current_setting('app.person_id', true), '')::uuid);
CREATE POLICY append ON decision FOR INSERT
  WITH CHECK (person_id = nullif(current_setting('app.person_id', true), '')::uuid);

-- Without a policy a change would silently touch no row; say no aloud, and to TRUNCATE too.
CREATE FUNCTION refuse_change() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
  RAISE EXCEPTION 'decisions are append only';
END $$;
CREATE TRIGGER append_only BEFORE UPDATE OR DELETE OR TRUNCATE ON decision
  FOR EACH STATEMENT EXECUTE FUNCTION refuse_change();
