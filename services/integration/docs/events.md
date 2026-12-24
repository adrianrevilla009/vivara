# Event catalog: integration

It publishes nothing for other services, except what every service does: entries for the audit trail (`vivara.audit.entry.v1`) and
the answer to an erasure.

It listens to:

| Event | Topic | Group | Why |
| --- | --- | --- | --- |
| `MembershipChanged` | `vivara.tenant.membership.v1` | `integration-news` | Webhook `member.changed` |
| Changes of bookings | `vivara.booking.booking.v1` | `integration-news` | Webhook `booking.changed` |
| Changes of appointments | `vivara.video-sessions.appointment.v1` | `integration-news` | Webhook `appointment.changed` |
| Changes of tenants | `vivara.tenant.tenant.v1` | `integration-tenants` | Keys of a suspended centre stop, and work again when it comes back |

Repeats are harmless: an event becomes deliveries once. What the webhooks send is described under `webhooks` in the
[contract](../../../contracts/openapi/integration/v1.yaml).
