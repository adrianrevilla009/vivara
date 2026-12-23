# platform-persistence

`TenantTransaction.execute(tenantId) { ... }` runs work in one transaction that
sees one tenant's rows. It sets `app.tenant_id` for that transaction only, and
each tenant table enforces it:

```sql
ALTER TABLE thing ENABLE ROW LEVEL SECURITY;
ALTER TABLE thing FORCE ROW LEVEL SECURITY;
CREATE POLICY tenant ON thing
  USING (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid);
```

Outside it no row is visible. The service's role must not be a superuser,
because superusers bypass row-level security.

`execute(tenantId, person) { ... }` also sets `app.person_id`, for tables where a row
belongs to one person inside a tenant: their policy compares both.

Two more bindings exist for data that is not read through a tenant:
`executeAs(person)` sets `app.person_id` and `executeAcrossTenants()` sets
`app.all_tenants` to `on`. Both write as `TenantId.PLATFORM`. A table opens
itself to them with a `FOR SELECT` policy; audit every use by an
operator of the second one. A scheduler passes `Actor.System` to find the tenants that
have work, and then changes each in its own `execute`.

A table of personal data needs a policy on the person instead of the one on the
tenant, because all of its rows belong to the platform tenant:

```sql
CREATE POLICY person ON consent
  USING (person_id = nullif(current_setting('app.person_id', true), '')::uuid);
```
