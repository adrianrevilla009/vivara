# Event catalog: video-sessions

| Event | Topic | Key | Schema | Consumers |
| --- | --- | --- | --- | --- |
| `AppointmentChanged` | `vivara.video-sessions.appointment.v1` | appointment id | [`appointment-changed/v1`](../../../contracts/events/video-sessions/appointment-changed/v1/) | `notification-appointments` |

It says `BOOKED`, `CANCELLED`, `STARTED` or `ENDED`, and holds nothing of the answers and notes. For one appointment the highest
revision counts.

It listens to:

| Event | Topic | Group | Why |
| --- | --- | --- | --- |
| `ConsentGranted`, `ConsentWithdrawn` | `vivara.identity.user.v1` | `video-sessions-consents` | Answers and notes need the client's consent |
| `MembershipChanged` | `vivara.tenant.membership.v1` | `video-sessions-members` | Whoever leaves loses coming appointments |

Repeats are harmless: the newest decision and the newest membership count.

Headers: `id` (event id), `tenant_id`, `type`, `traceparent`. The payload is Avro in
single-object encoding. Delivery is at least once and ordered per key; failed
messages go to the topic with `-dlt` at its end.
