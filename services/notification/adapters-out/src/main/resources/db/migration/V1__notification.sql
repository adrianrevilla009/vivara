-- How to reach a person of a tenant, as their own sign-in told.
CREATE TABLE contact (
  tenant_id     uuid        NOT NULL,
  person_id     uuid        NOT NULL,
  email         text,
  language      text        NOT NULL,
  time_zone     text        NOT NULL,
  wants_email   boolean     NOT NULL,
  wants_push    boolean     NOT NULL,
  quiet_from    time,
  quiet_to      time,
  remind_minutes int        NOT NULL,
  PRIMARY KEY (tenant_id, person_id)
);

-- Browsers of a person that take messages.
CREATE TABLE subscription (
  id         uuid        NOT NULL,
  tenant_id  uuid        NOT NULL,
  person_id  uuid        NOT NULL,
  endpoint   text        NOT NULL,
  key        bytea       NOT NULL,
  secret     bytea       NOT NULL,
  PRIMARY KEY (tenant_id, person_id, id),
  FOREIGN KEY (tenant_id, person_id) REFERENCES contact ON DELETE CASCADE
);

-- The newest change of a booking that was heard of.
CREATE TABLE booking (
  tenant_id  uuid        NOT NULL,
  booking_id uuid        NOT NULL,
  revision   bigint      NOT NULL,
  until      timestamptz NOT NULL,
  PRIMARY KEY (tenant_id, booking_id)
);

-- The newest word of the tenant service about a person.
CREATE TABLE member (
  tenant_id uuid        NOT NULL,
  person_id uuid        NOT NULL,
  here      boolean     NOT NULL,
  noted_at  timestamptz NOT NULL,
  PRIMARY KEY (tenant_id, person_id)
);

CREATE TABLE message (
  id         uuid        PRIMARY KEY,
  tenant_id  uuid        NOT NULL,
  person_id  uuid        NOT NULL,
  booking_id uuid        NOT NULL,
  kind       text        NOT NULL,
  channel    text        NOT NULL,
  class_name text        NOT NULL,
  place      text        NOT NULL,
  time_zone  text        NOT NULL,
  starts_at  timestamptz NOT NULL,
  due_at     timestamptz NOT NULL,
  -- When it may be tried next; while somebody tries, the end of their claim.
  next_at    timestamptz NOT NULL,
  state      text        NOT NULL,
  attempts   int         NOT NULL DEFAULT 0,
  reason     text,
  sent_at    timestamptz
);
CREATE INDEX message_due ON message (channel, next_at) WHERE state = 'PENDING';
CREATE INDEX message_failed ON message (id) WHERE state = 'FAILED';
CREATE INDEX message_booking ON message (booking_id) WHERE state = 'PENDING';
CREATE INDEX message_old ON message (starts_at);

DO $$
DECLARE
  name text;
BEGIN
  FOREACH name IN ARRAY ARRAY['contact', 'subscription', 'booking', 'member', 'message']
  LOOP
    EXECUTE format('ALTER TABLE %I ENABLE ROW LEVEL SECURITY', name);
    EXECUTE format('ALTER TABLE %I FORCE ROW LEVEL SECURITY', name);
    EXECUTE format('CREATE POLICY tenant ON %I USING (tenant_id = nullif(current_setting(''app.tenant_id'', true), '''')::uuid)', name);
  END LOOP;
END $$;
-- The sender has to find what is due, and operators what failed. Neither table says how to reach anybody.
CREATE POLICY every_tenant ON message FOR SELECT USING (current_setting('app.all_tenants', true) = 'on');
