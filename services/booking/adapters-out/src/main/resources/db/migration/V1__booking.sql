-- Lets one exclusion constraint compare an id and a period.
CREATE EXTENSION IF NOT EXISTS btree_gist;

CREATE TABLE location (
  id        uuid PRIMARY KEY,
  tenant_id uuid NOT NULL,
  name      text NOT NULL,
  time_zone text NOT NULL
);
CREATE INDEX location_tenant ON location (tenant_id);

CREATE TABLE closed_day (
  tenant_id   uuid NOT NULL,
  location_id uuid NOT NULL REFERENCES location,
  date        date NOT NULL,
  PRIMARY KEY (tenant_id, location_id, date)
);

CREATE TABLE room (
  id          uuid PRIMARY KEY,
  tenant_id   uuid NOT NULL,
  location_id uuid NOT NULL REFERENCES location,
  name        text NOT NULL,
  capacity    int  NOT NULL
);
CREATE INDEX room_tenant ON room (tenant_id);

CREATE TABLE class_type (
  id             uuid PRIMARY KEY,
  tenant_id      uuid NOT NULL,
  name           text NOT NULL,
  minutes        int  NOT NULL,
  capacity       int  NOT NULL,
  opens_minutes  int  NOT NULL, -- before the class
  cancel_minutes int  NOT NULL, -- before the class
  waitlist       int  NOT NULL
);
CREATE INDEX class_type_tenant ON class_type (tenant_id);

CREATE TABLE weekly_class (
  id              uuid PRIMARY KEY,
  tenant_id       uuid NOT NULL,
  type_id         uuid NOT NULL REFERENCES class_type,
  room_id         uuid NOT NULL REFERENCES room,
  instructor_id   uuid,
  instructor_name text,
  day             int  NOT NULL, -- 1 is Monday
  time            time NOT NULL, -- local to the location
  valid_from      date NOT NULL,
  valid_until     date
);
CREATE INDEX weekly_class_tenant ON weekly_class (tenant_id);

-- Copies what the class was planned with; later changes do not touch it.
CREATE TABLE session (
  id              uuid        PRIMARY KEY,
  tenant_id       uuid        NOT NULL,
  type_id         uuid        NOT NULL,
  name            text        NOT NULL,
  location_id     uuid        NOT NULL,
  place           text        NOT NULL,
  time_zone       text        NOT NULL,
  room_id         uuid        NOT NULL,
  instructor_id   uuid,
  instructor_name text,
  starts_at       timestamptz NOT NULL,
  ends_at         timestamptz NOT NULL,
  capacity        int         NOT NULL,
  opens_minutes   int         NOT NULL,
  cancel_minutes  int         NOT NULL,
  waitlist        int         NOT NULL,
  weekly_id       uuid,       -- the weekly class may be gone
  status          text        NOT NULL,
  UNIQUE (tenant_id, weekly_id, starts_at),
  CONSTRAINT one_class_per_room EXCLUDE USING gist
    (room_id WITH =, tstzrange(starts_at, ends_at) WITH &&) WHERE (status <> 'CANCELLED'),
  CONSTRAINT one_class_per_instructor EXCLUDE USING gist
    (tenant_id WITH =, instructor_id WITH =, tstzrange(starts_at, ends_at) WITH &&) WHERE (status <> 'CANCELLED')
);
CREATE INDEX session_start ON session (tenant_id, starts_at);

CREATE TABLE booking (
  id         uuid        PRIMARY KEY,
  tenant_id  uuid        NOT NULL,
  session_id uuid        NOT NULL REFERENCES session,
  person_id  uuid        NOT NULL,
  status     text        NOT NULL,
  code       text        NOT NULL,
  booked_at  timestamptz NOT NULL,
  free_until timestamptz NOT NULL,
  revision   bigint      NOT NULL,
  -- The order of the waitlist; clocks cannot tell two in the same instant apart.
  position   bigint      GENERATED ALWAYS AS IDENTITY,
  UNIQUE (tenant_id, code)
);
CREATE INDEX booking_session ON booking (session_id);
CREATE INDEX booking_person ON booking (tenant_id, person_id);
-- The rules say so already; this holds if they ever fail.
CREATE UNIQUE INDEX one_booking_per_person ON booking (session_id, person_id)
  WHERE status IN ('BOOKED', 'WAITING', 'ATTENDED', 'MISSED');

CREATE TABLE policy (
  tenant_id     uuid PRIMARY KEY,
  most_upcoming int  NOT NULL,
  strikes       int  NOT NULL
);

-- The newest word of the tenant service about a person.
CREATE TABLE member (
  tenant_id uuid        NOT NULL,
  person_id uuid        NOT NULL,
  here      boolean     NOT NULL,
  noted_at  timestamptz NOT NULL,
  PRIMARY KEY (tenant_id, person_id)
);

DO $$
DECLARE
  name text;
BEGIN
  FOREACH name IN ARRAY ARRAY['location', 'closed_day', 'room', 'class_type', 'weekly_class', 'session', 'booking', 'policy', 'member']
  LOOP
    EXECUTE format('ALTER TABLE %I ENABLE ROW LEVEL SECURITY', name);
    EXECUTE format('ALTER TABLE %I FORCE ROW LEVEL SECURITY', name);
    EXECUTE format('CREATE POLICY tenant ON %I USING (tenant_id = nullif(current_setting(''app.tenant_id'', true), '''')::uuid)', name);
  END LOOP;
END $$;
-- The scheduler has to know which tenants plan classes.
CREATE POLICY scheduler ON weekly_class FOR SELECT USING (current_setting('app.all_tenants', true) = 'on');
