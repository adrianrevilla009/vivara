-- Lets one exclusion constraint compare an id and a period.
CREATE EXTENSION IF NOT EXISTS btree_gist;

-- What a professional offers; hours are local to the zone.
CREATE TABLE offer (
  tenant_id     uuid  NOT NULL,
  professional  uuid  NOT NULL,
  name          text  NOT NULL,
  title         text  NOT NULL,
  minutes       int   NOT NULL,
  pause         int   NOT NULL,
  time_zone     text  NOT NULL,
  hours         jsonb NOT NULL,
  questions     jsonb NOT NULL,
  PRIMARY KEY (tenant_id, professional)
);

-- Copies what was offered; later changes do not touch it.
CREATE TABLE appointment (
  id                uuid        PRIMARY KEY,
  tenant_id         uuid        NOT NULL,
  professional      uuid        NOT NULL,
  professional_name text        NOT NULL,
  client            uuid        NOT NULL,
  client_name       text        NOT NULL,
  title             text        NOT NULL,
  time_zone         text        NOT NULL,
  starts_at         timestamptz NOT NULL,
  ends_at           timestamptz NOT NULL,
  questions         jsonb       NOT NULL,
  status            text        NOT NULL,
  revision          bigint      NOT NULL,
  -- Since when a room may exist on the video server; null once it is closed.
  room_since        timestamptz
);
CREATE INDEX appointment_professional ON appointment (tenant_id, professional, starts_at);
CREATE INDEX appointment_client ON appointment (tenant_id, client, starts_at);
CREATE INDEX appointment_room ON appointment (room_since) WHERE room_since IS NOT NULL;

-- One row for each of the two people, so that one constraint keeps both from two appointments at a time,
-- whether they are client or professional.
CREATE TABLE attendance (
  appointment_id uuid      NOT NULL REFERENCES appointment ON DELETE CASCADE,
  tenant_id      uuid      NOT NULL,
  person_id      uuid      NOT NULL,
  period         tstzrange NOT NULL,
  PRIMARY KEY (appointment_id, person_id),
  CONSTRAINT one_at_a_time EXCLUDE USING gist (tenant_id WITH =, person_id WITH =, period WITH &&)
);

-- Health data. Each table says itself who may see a row, so a mistake in the service shows nothing.
CREATE TABLE answers (
  appointment_id uuid  PRIMARY KEY REFERENCES appointment ON DELETE CASCADE,
  tenant_id      uuid  NOT NULL,
  professional   uuid  NOT NULL,
  client         uuid  NOT NULL,
  answers        jsonb NOT NULL
);
CREATE TABLE private_note (
  appointment_id uuid PRIMARY KEY REFERENCES appointment ON DELETE CASCADE,
  tenant_id      uuid NOT NULL,
  professional   uuid NOT NULL,
  text           text NOT NULL
);
CREATE TABLE summary (
  appointment_id uuid    PRIMARY KEY REFERENCES appointment ON DELETE CASCADE,
  tenant_id      uuid    NOT NULL,
  professional   uuid    NOT NULL,
  client         uuid    NOT NULL,
  text           text    NOT NULL,
  shared         boolean NOT NULL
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
  offering  boolean     NOT NULL, -- whether their role allows appointments with clients
  noted_at  timestamptz NOT NULL,
  PRIMARY KEY (tenant_id, person_id)
);

DO $$
DECLARE
  name text;
BEGIN
  FOREACH name IN ARRAY ARRAY['offer', 'appointment', 'attendance', 'answers', 'private_note', 'summary', 'health_consent', 'member']
  LOOP
    EXECUTE format('ALTER TABLE %I ENABLE ROW LEVEL SECURITY', name);
    EXECUTE format('ALTER TABLE %I FORCE ROW LEVEL SECURITY', name);
  END LOOP;
  FOREACH name IN ARRAY ARRAY['offer', 'appointment', 'attendance', 'member']
  LOOP
    EXECUTE format('CREATE POLICY tenant ON %I USING (tenant_id = nullif(current_setting(''app.tenant_id'', true), '''')::uuid)', name);
  END LOOP;
END $$;

-- The scheduler has to find rooms to close.
CREATE POLICY scheduler ON appointment FOR SELECT USING (current_setting('app.all_tenants', true) = 'on');

CREATE POLICY client ON answers
  USING (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid
    AND client = nullif(current_setting('app.person_id', true), '')::uuid);
CREATE POLICY professional ON answers FOR SELECT
  USING (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid
    AND professional = nullif(current_setting('app.person_id', true), '')::uuid);
CREATE POLICY professional ON private_note
  USING (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid
    AND professional = nullif(current_setting('app.person_id', true), '')::uuid);
CREATE POLICY professional ON summary
  USING (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid
    AND professional = nullif(current_setting('app.person_id', true), '')::uuid);
CREATE POLICY client ON summary FOR SELECT
  USING (shared AND tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid
    AND client = nullif(current_setting('app.person_id', true), '')::uuid);

-- A professional has to know whether their client agreed. The row says a version and nothing else.
CREATE POLICY anybody ON health_consent FOR SELECT USING (true);
CREATE POLICY follow ON health_consent
  USING (person_id = nullif(current_setting('app.person_id', true), '')::uuid
    AND current_setting('app.tenant_id', true) = '00000000-0000-0000-0000-000000000000');
