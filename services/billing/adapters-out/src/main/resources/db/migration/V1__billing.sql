CREATE TABLE product (
  id              uuid    PRIMARY KEY,
  tenant_id       uuid    NOT NULL,
  name            text    NOT NULL,
  cents           bigint  NOT NULL CHECK (cents > 0),
  kind            text    NOT NULL CHECK (kind IN ('PACK', 'MEMBERSHIP')),
  -- Null for a membership without a limit.
  credits         int     CHECK (credits > 0),
  valid_days      int     CHECK ((kind = 'PACK') = (valid_days IS NOT NULL)),
  archived        boolean NOT NULL DEFAULT false
);
CREATE INDEX product_tenant ON product (tenant_id) WHERE NOT archived;

CREATE TABLE account (
  tenant_id   uuid    PRIMARY KEY,
  ref         text    NOT NULL UNIQUE,
  takes_money boolean NOT NULL
);

CREATE TABLE purchase (
  id         uuid        PRIMARY KEY,
  tenant_id  uuid        NOT NULL,
  person_id  uuid        NOT NULL,
  name       text        NOT NULL,
  cents      bigint      NOT NULL,
  kind       text        NOT NULL,
  credits    int,
  valid_days int,
  at         timestamptz NOT NULL,
  state      text        NOT NULL,
  payment    text,
  -- The page of the provider on which it is paid.
  checkout   text
);
CREATE INDEX purchase_tenant ON purchase (tenant_id, id);
CREATE INDEX purchase_payment ON purchase (payment);

CREATE TABLE membership (
  purchase_id     uuid        PRIMARY KEY REFERENCES purchase,
  tenant_id       uuid        NOT NULL,
  person_id       uuid        NOT NULL,
  name            text        NOT NULL,
  monthly_credits int,
  subscription    text        NOT NULL,
  status          text        NOT NULL,
  ending          boolean     NOT NULL,
  period_end      timestamptz,
  paid_until      timestamptz
);
CREATE INDEX membership_person ON membership (tenant_id, person_id);

CREATE TABLE invoice (
  ref         text        PRIMARY KEY,
  tenant_id   uuid        NOT NULL,
  -- Null for what the tenant pays the platform.
  person_id   uuid,
  purchase_id uuid        REFERENCES purchase,
  number      text,
  cents       bigint      NOT NULL,
  -- What the ledger should have for it once it is paid.
  credits     int         NOT NULL,
  status      text        NOT NULL,
  page        text,
  pdf         text,
  issued_at   timestamptz NOT NULL
);
CREATE INDEX invoice_person ON invoice (tenant_id, person_id, issued_at);
CREATE INDEX invoice_purchase ON invoice (purchase_id);

CREATE TABLE credit_lot (
  id         uuid        PRIMARY KEY,
  tenant_id  uuid        NOT NULL,
  person_id  uuid        NOT NULL,
  expires_at timestamptz
);
CREATE INDEX credit_lot_person ON credit_lot (tenant_id, person_id);

CREATE TABLE credit_entry (
  id        bigint      GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  tenant_id uuid        NOT NULL,
  person_id uuid        NOT NULL,
  lot_id    uuid        NOT NULL REFERENCES credit_lot,
  kind      text        NOT NULL CHECK (kind IN ('GRANT', 'SPEND', 'REFUND', 'EXPIRE', 'REVOKE')),
  credits   int         NOT NULL CHECK ((credits > 0) = (kind IN ('GRANT', 'REFUND')) AND credits <> 0),
  reason    text        NOT NULL,
  at        timestamptz NOT NULL
);
CREATE INDEX credit_entry_lot ON credit_entry (lot_id);
CREATE INDEX credit_entry_person ON credit_entry (tenant_id, person_id, id);
CREATE INDEX credit_entry_reason ON credit_entry (tenant_id, reason);
-- One grant for a lot, one spending and one refund of it for a booking: a repeated message cannot count twice.
CREATE UNIQUE INDEX credit_entry_once ON credit_entry (lot_id, kind, reason);

-- The ledger is history: a mistake is corrected with another line.
CREATE FUNCTION ledger_is_append_only() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
  RAISE EXCEPTION 'The ledger is never changed';
END $$;
CREATE TRIGGER append_only BEFORE UPDATE OR DELETE OR TRUNCATE ON credit_entry
  FOR EACH STATEMENT EXECUTE FUNCTION ledger_is_append_only();

CREATE TABLE booking_payment (
  booking_id uuid PRIMARY KEY,
  tenant_id  uuid NOT NULL,
  person_id  uuid NOT NULL,
  state      text NOT NULL
);

CREATE TABLE tenant_plan (
  tenant_id    uuid        PRIMARY KEY,
  plan         text        NOT NULL,
  subscription text        NOT NULL,
  status       text        NOT NULL,
  ending       boolean     NOT NULL,
  period_end   timestamptz
);

-- Messages of the payment provider that were taken in.
CREATE TABLE provider_message (
  id        text        PRIMARY KEY,
  tenant_id uuid        NOT NULL,
  taken_at  timestamptz NOT NULL DEFAULT now()
);

DO $$
DECLARE
  name text;
BEGIN
  FOREACH name IN ARRAY ARRAY['product', 'account', 'purchase', 'membership', 'invoice', 'credit_lot', 'credit_entry',
                              'booking_payment', 'tenant_plan', 'provider_message']
  LOOP
    EXECUTE format('ALTER TABLE %I ENABLE ROW LEVEL SECURITY', name);
    EXECUTE format('ALTER TABLE %I FORCE ROW LEVEL SECURITY', name);
    EXECUTE format('CREATE POLICY tenant ON %I USING (tenant_id = nullif(current_setting(''app.tenant_id'', true), '''')::uuid)', name);
  END LOOP;
  -- A message of the provider names an account and no tenant, and the scheduler looks for credits that ran out.
  FOREACH name IN ARRAY ARRAY['account', 'credit_lot', 'credit_entry']
  LOOP
    EXECUTE format('CREATE POLICY system ON %I FOR SELECT USING (current_setting(''app.all_tenants'', true) = ''on'')', name);
  END LOOP;
END $$;
