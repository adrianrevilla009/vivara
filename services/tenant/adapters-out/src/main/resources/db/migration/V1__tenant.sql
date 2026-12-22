-- Three kinds of transaction read these tables: one tenant's (app.tenant_id),
-- one person's (app.person_id) and an operator's (app.all_tenants), see ADR 0010.
CREATE TABLE tenant (
  tenant_id  uuid        PRIMARY KEY,
  name       text        NOT NULL,
  type       text        NOT NULL,
  plan       text        NOT NULL,
  time_zone  text        NOT NULL,
  language   text        NOT NULL,
  status     text        NOT NULL,
  created_at timestamptz NOT NULL
);

-- Email and name are personal data: a member who leaves is deleted.
CREATE TABLE member (
  id        uuid        PRIMARY KEY,
  tenant_id uuid        NOT NULL REFERENCES tenant,
  person_id uuid        NOT NULL,
  email     text        NOT NULL,
  name      text,
  role      text        NOT NULL,
  joined_at timestamptz NOT NULL,
  UNIQUE (tenant_id, person_id)
);
CREATE INDEX member_person ON member (person_id);

-- Revoked and expired invitations are deleted, accepted ones with the membership.
CREATE TABLE invitation (
  id          uuid        PRIMARY KEY,
  tenant_id   uuid        NOT NULL REFERENCES tenant,
  email       text        NOT NULL,
  role        text        NOT NULL,
  secret_hash text        NOT NULL,
  status      text        NOT NULL,
  expires_at  timestamptz NOT NULL,
  invited_by  uuid
);
CREATE UNIQUE INDEX invitation_open ON invitation (tenant_id, email) WHERE status = 'PENDING';

ALTER TABLE tenant ENABLE ROW LEVEL SECURITY;
ALTER TABLE tenant FORCE ROW LEVEL SECURITY;
ALTER TABLE member ENABLE ROW LEVEL SECURITY;
ALTER TABLE member FORCE ROW LEVEL SECURITY;
ALTER TABLE invitation ENABLE ROW LEVEL SECURITY;
ALTER TABLE invitation FORCE ROW LEVEL SECURITY;

CREATE POLICY tenant ON tenant USING (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid);
CREATE POLICY tenant ON member USING (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid);
CREATE POLICY tenant ON invitation USING (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid);

-- A person sees their own memberships and the tenants they belong to.
CREATE POLICY person ON member FOR SELECT
  USING (person_id = nullif(current_setting('app.person_id', true), '')::uuid);
CREATE POLICY person ON tenant FOR SELECT
  USING (EXISTS (
    SELECT FROM member m
    WHERE m.tenant_id = tenant.tenant_id AND m.person_id = nullif(current_setting('app.person_id', true), '')::uuid
  ));

-- Operators see tenants, never their people.
CREATE POLICY operator ON tenant FOR SELECT USING (current_setting('app.all_tenants', true) = 'on');
