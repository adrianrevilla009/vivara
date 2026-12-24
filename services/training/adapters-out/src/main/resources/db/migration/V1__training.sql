-- What can be trained. Without a tenant it is everybody's, with a name in each language.
CREATE TABLE exercise (
  id         uuid    PRIMARY KEY,
  tenant_id  uuid,
  name       text,
  name_en    text,
  name_es    text,
  measure    text    NOT NULL,
  muscles    text[]  NOT NULL,
  equipment  text    NOT NULL,
  retired    boolean NOT NULL DEFAULT false,
  CONSTRAINT named CHECK (CASE WHEN tenant_id IS NULL THEN num_nonnulls(name_en, name_es) = 2 ELSE name IS NOT NULL END)
);
CREATE INDEX exercise_tenant ON exercise (tenant_id);

CREATE TABLE program (
  id         uuid  PRIMARY KEY,
  tenant_id  uuid  NOT NULL,
  title      text  NOT NULL,
  sessions   jsonb NOT NULL
);
CREATE INDEX program_tenant ON program (tenant_id);

-- Copies the program as it was; later changes do not touch it.
CREATE TABLE assignment (
  id          uuid  PRIMARY KEY,
  tenant_id   uuid  NOT NULL,
  person_id   uuid  NOT NULL,
  person_name text  NOT NULL,
  title       text  NOT NULL,
  starts_on   date  NOT NULL,
  sessions    jsonb NOT NULL
);
CREATE INDEX assignment_person ON assignment (tenant_id, person_id);

-- What people did. Health data, which only they read.
CREATE TABLE workout (
  id           uuid  PRIMARY KEY,
  tenant_id    uuid  NOT NULL,
  person_id    uuid  NOT NULL,
  done_on      date  NOT NULL,
  title        text  NOT NULL,
  seconds      int,
  note         text  NOT NULL,
  source       text  NOT NULL,
  metres       int,
  kcal         int,
  heart_rate   int,
  -- Of those out of files, to tell the same workout in another file.
  started_at   timestamptz
);
CREATE INDEX workout_person ON workout (tenant_id, person_id, done_on DESC, id DESC);
CREATE INDEX workout_start ON workout (tenant_id, person_id, started_at) WHERE started_at IS NOT NULL;

CREATE TABLE work_set (
  workout_id  uuid     NOT NULL REFERENCES workout ON DELETE CASCADE,
  place       int      NOT NULL,
  tenant_id   uuid     NOT NULL,
  person_id   uuid     NOT NULL,
  exercise_id uuid     NOT NULL REFERENCES exercise,
  reps        int,
  grams       int,
  seconds     int,
  metres      int,
  effort      int,
  PRIMARY KEY (workout_id, place)
);
CREATE INDEX work_set_exercise ON work_set (tenant_id, person_id, exercise_id);

-- Which session was done, and nothing of how. Staff read this while the person agrees.
CREATE TABLE session_done (
  assignment_id uuid NOT NULL REFERENCES assignment ON DELETE CASCADE,
  place         int  NOT NULL,
  tenant_id     uuid NOT NULL,
  workout_id    uuid NOT NULL REFERENCES workout ON DELETE CASCADE,
  PRIMARY KEY (assignment_id, place)
);
CREATE INDEX session_done_workout ON session_done (workout_id);

-- The workout of the day.
CREATE TABLE wod (
  id         uuid PRIMARY KEY,
  tenant_id  uuid NOT NULL,
  done_on    date NOT NULL,
  title      text NOT NULL,
  text       text NOT NULL,
  scoring    text NOT NULL
);
CREATE INDEX wod_day ON wod (tenant_id, done_on);

-- Of a workout of the day or of a benchmark.
CREATE TABLE result (
  id         uuid    PRIMARY KEY,
  tenant_id  uuid    NOT NULL,
  person_id  uuid    NOT NULL,
  wod_id     uuid    REFERENCES wod ON DELETE CASCADE,
  benchmark  text,
  done_on    date    NOT NULL,
  value      bigint  NOT NULL,
  finished   boolean NOT NULL,
  scaled     boolean NOT NULL,
  splits     int[]   NOT NULL,
  CONSTRAINT of_one CHECK (num_nonnulls(wod_id, benchmark) = 1),
  CONSTRAINT once_a_wod UNIQUE (wod_id, person_id)
);
CREATE INDEX result_benchmark ON result (tenant_id, benchmark, person_id) WHERE benchmark IS NOT NULL;

-- Who wants to be on leaderboards, and as whom. Without a row nobody sees anything.
CREATE TABLE visibility (
  tenant_id uuid NOT NULL,
  person_id uuid NOT NULL,
  name      text NOT NULL,
  PRIMARY KEY (tenant_id, person_id)
);

-- Body measures and daily figures: one for each day and kind.
CREATE TABLE figure (
  tenant_id uuid    NOT NULL,
  person_id uuid    NOT NULL,
  kind      text    NOT NULL,
  noted_on  date    NOT NULL,
  value     numeric NOT NULL,
  source    text    NOT NULL,
  PRIMARY KEY (tenant_id, person_id, kind, noted_on)
);

-- What people agreed to in the identity service; it holds in every tenant.
CREATE TABLE health_consent (
  person_id  uuid        PRIMARY KEY,
  tenant_id  uuid        NOT NULL,
  version    integer, -- of the text they agreed to; null after a no
  decided_at timestamptz NOT NULL
);

-- The newest word of the tenant service about a person.
CREATE TABLE member (
  tenant_id uuid        NOT NULL,
  person_id uuid        NOT NULL,
  here      boolean     NOT NULL,
  noted_at  timestamptz NOT NULL,
  PRIMARY KEY (tenant_id, person_id)
);

-- Whether others may see the results of a person: they chose it, still agree, and are still here.
CREATE FUNCTION is_shown(tenant uuid, person uuid) RETURNS boolean LANGUAGE sql STABLE AS $$
  SELECT EXISTS (SELECT 1 FROM visibility v WHERE v.tenant_id = tenant AND v.person_id = person)
    AND EXISTS (SELECT 1 FROM health_consent c WHERE c.person_id = person AND c.version >= 1) -- CONSENT_VERSION
    AND NOT EXISTS (SELECT 1 FROM member m WHERE m.tenant_id = tenant AND m.person_id = person AND NOT m.here)
$$;

DO $$
DECLARE
  name text;
  tenant CONSTANT text := 'tenant_id = nullif(current_setting(''app.tenant_id'', true), '''')::uuid';
  own CONSTANT text := tenant || ' AND person_id = nullif(current_setting(''app.person_id'', true), '''')::uuid';
BEGIN
  FOREACH name IN ARRAY ARRAY['exercise', 'program', 'assignment', 'workout', 'work_set', 'session_done', 'wod', 'result',
    'visibility', 'figure', 'health_consent', 'member']
  LOOP
    EXECUTE format('ALTER TABLE %I ENABLE ROW LEVEL SECURITY', name);
    EXECUTE format('ALTER TABLE %I FORCE ROW LEVEL SECURITY', name);
  END LOOP;
  FOREACH name IN ARRAY ARRAY['exercise', 'program', 'assignment', 'wod', 'member']
  LOOP
    EXECUTE format('CREATE POLICY tenant ON %I USING (%s)', name, tenant);
  END LOOP;
  FOREACH name IN ARRAY ARRAY['workout', 'work_set', 'result', 'visibility', 'figure']
  LOOP
    EXECUTE format('CREATE POLICY own ON %I USING (%s)', name, own);
  END LOOP;
  EXECUTE format('CREATE POLICY agreed ON session_done USING (%s AND EXISTS (SELECT 1 FROM assignment a
    WHERE a.id = assignment_id AND (a.person_id = nullif(current_setting(''app.person_id'', true), '''')::uuid
      OR EXISTS (SELECT 1 FROM health_consent c WHERE c.person_id = a.person_id AND c.version >= 1))))', tenant);
  EXECUTE format('CREATE POLICY everybody ON visibility FOR SELECT USING (%s)', tenant);
  EXECUTE format('CREATE POLICY shown ON result FOR SELECT USING (%s AND is_shown(tenant_id, person_id))', tenant);
END $$;

CREATE POLICY everybody ON exercise FOR SELECT USING (tenant_id IS NULL);

-- A leaderboard asks whether people still agree. The row says a version and nothing else.
CREATE POLICY anybody ON health_consent FOR SELECT USING (true);
-- Whoever takes the consent back is on no leaderboard any more, in no tenant.
CREATE POLICY follow ON visibility
  USING (person_id = nullif(current_setting('app.person_id', true), '')::uuid
    AND current_setting('app.tenant_id', true) = '00000000-0000-0000-0000-000000000000');
CREATE POLICY follow ON health_consent
  USING (person_id = nullif(current_setting('app.person_id', true), '')::uuid
    AND current_setting('app.tenant_id', true) = '00000000-0000-0000-0000-000000000000');
