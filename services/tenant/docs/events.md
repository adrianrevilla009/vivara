# Event catalog: tenant

| Event | Topic | Key | Schema |
| --- | --- | --- | --- |
| `TenantCreated` | `vivara.tenant.tenant.v1` | tenant id | [`tenant-created/v1`](../../../contracts/events/tenant/tenant-created/v1/) |
| `TenantStatusChanged` | `vivara.tenant.tenant.v1` | tenant id | [`tenant-status-changed/v1`](../../../contracts/events/tenant/tenant-status-changed/v1/) |
| `EntitlementsChanged` | `vivara.tenant.tenant.v1` | tenant id | [`entitlements-changed/v1`](../../../contracts/events/tenant/entitlements-changed/v1/) |
| `MembershipChanged` | `vivara.tenant.membership.v1` | person id | [`membership-changed/v1`](../../../contracts/events/tenant/membership-changed/v1/) |
| `AuditRecorded` | `vivara.audit.entry.v1` | target id | [`audit-recorded/v1`](../../../contracts/events/audit/audit-recorded/v1/) |

The service also consumes `MembershipChanged` and `TenantStatusChanged` itself
(group `tenant-token-claims`) to bring tokens in step. `integration` makes webhooks of `MembershipChanged` (group `integration-news`),
and its keys follow `TenantStatusChanged` (group `integration-tenants`).

Headers: `id` (event id), `tenant_id`, `type`, `traceparent`. The payload is Avro in
single-object encoding. Delivery is at least once and ordered per key. Events
never carry a member's name or address. `TenantCreated` carries the name of the
tenant, which for a `SOLO` tenant can be a person's.

To forget a person, it reads `ErasureRequested` on `vivara.privacy.erasure.v1` (group `tenant-erasure`) and answers with `PersonErased` on
`vivara.privacy.answer.v1` ([ADR 0017](../../../docs/adr/0017-export-and-erasure.md)).
