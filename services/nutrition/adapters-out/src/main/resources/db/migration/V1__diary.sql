-- Everything here is health data. Rows are seen by their person only, in the tenant where they were written.
CREATE TABLE diary_day (
  tenant_id uuid   NOT NULL,
  person_id uuid   NOT NULL,
  date      date   NOT NULL,
  -- Counts changes; writing it also makes changes of one day wait for each other.
  revision  bigint NOT NULL,
  PRIMARY KEY (tenant_id, person_id, date)
);

CREATE TABLE diary_entry (
  id        uuid        PRIMARY KEY,
  tenant_id uuid        NOT NULL,
  person_id uuid        NOT NULL,
  date      date        NOT NULL,
  meal      text        NOT NULL,
  -- FOOD has food_id, brand, quantity and measure; QUICK has none of them.
  kind      text        NOT NULL,
  food_id   uuid,
  name      text,
  brand     text,
  quantity  numeric(8, 3),
  measure   text,
  -- Of FOOD in the base amount of its measure, of QUICK as eaten.
  nutrients jsonb       NOT NULL,
  -- The order of logging: entries copied together share their time.
  position  bigint      GENERATED ALWAYS AS IDENTITY,
  logged_at timestamptz NOT NULL,
  FOREIGN KEY (tenant_id, person_id, date) REFERENCES diary_day
);
CREATE INDEX diary_entry_day ON diary_entry (tenant_id, person_id, date);

-- What people agreed to in the identity service; it holds in every tenant.
CREATE TABLE health_consent (
  person_id  uuid        PRIMARY KEY,
  tenant_id  uuid        NOT NULL,
  version    integer, -- of the text they agreed to; null after a no
  decided_at timestamptz NOT NULL
);

ALTER TABLE diary_day ENABLE ROW LEVEL SECURITY;
ALTER TABLE diary_day FORCE ROW LEVEL SECURITY;
CREATE POLICY owner ON diary_day
  USING (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid
    AND person_id = nullif(current_setting('app.person_id', true), '')::uuid);

ALTER TABLE diary_entry ENABLE ROW LEVEL SECURITY;
ALTER TABLE diary_entry FORCE ROW LEVEL SECURITY;
CREATE POLICY owner ON diary_entry
  USING (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid
    AND person_id = nullif(current_setting('app.person_id', true), '')::uuid);

ALTER TABLE health_consent ENABLE ROW LEVEL SECURITY;
ALTER TABLE health_consent FORCE ROW LEVEL SECURITY;
CREATE POLICY person ON health_consent FOR SELECT
  USING (person_id = nullif(current_setting('app.person_id', true), '')::uuid);
CREATE POLICY follow ON health_consent
  USING (person_id = nullif(current_setting('app.person_id', true), '')::uuid
    AND current_setting('app.tenant_id', true) = '00000000-0000-0000-0000-000000000000');
