-- Read models of the nutrition service's events. Health data, seen by its person only.
CREATE TABLE nutrition_day (
  tenant_id  uuid    NOT NULL,
  person_id  uuid    NOT NULL,
  date       date    NOT NULL,
  revision   bigint  NOT NULL,
  entries    integer NOT NULL,
  totals     jsonb   NOT NULL,
  incomplete text[]  NOT NULL,
  PRIMARY KEY (tenant_id, person_id, date)
);

CREATE TABLE nutrition_target (
  tenant_id  uuid   NOT NULL,
  person_id  uuid   NOT NULL,
  valid_from date   NOT NULL,
  revision   bigint NOT NULL,
  nutrients  jsonb, -- null once removed
  PRIMARY KEY (tenant_id, person_id, valid_from)
);

ALTER TABLE nutrition_day ENABLE ROW LEVEL SECURITY;
ALTER TABLE nutrition_day FORCE ROW LEVEL SECURITY;
CREATE POLICY owner ON nutrition_day
  USING (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid
    AND person_id = nullif(current_setting('app.person_id', true), '')::uuid);

ALTER TABLE nutrition_target ENABLE ROW LEVEL SECURITY;
ALTER TABLE nutrition_target FORCE ROW LEVEL SECURITY;
CREATE POLICY owner ON nutrition_target
  USING (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid
    AND person_id = nullif(current_setting('app.person_id', true), '')::uuid);
