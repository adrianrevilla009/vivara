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
