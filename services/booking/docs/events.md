# Event catalog: booking

| Event | Topic | Key | Schema | Consumers |
| --- | --- | --- | --- | --- |
| `BookingChanged` | `vivara.booking.booking.v1` | booking id | [`booking-changed/v1`](../../../contracts/events/booking/booking-changed/v1/) | `notification`, and `integration` for the webhooks of centres |
| `CreditsRequested` | `vivara.booking.credit-request.v1` | booking id | [`credits-requested/v1`](../../../contracts/events/booking/credits-requested/v1/) | `billing` |

The first carries the whole booking and names the person by id only. The highest `revision`
of a booking counts.

Staff actions go to the audit log: `booking.added`, `booking.removed`, `booking.attended`, `class.cancelled`, `class.completed`,
`location.closed`, `policy.changed` and `weekly-class.ended`.

It listens to `MembershipChanged` on `vivara.tenant.membership.v1` (group
`booking-members`): a removed member gives back the places of
coming classes and books no more. Only the newest event about a person counts.

It also listens to `CreditsAnswered` on `vivara.billing.credit-answer.v1` (group
`booking-payments`). Only a booking that is `PAYING` takes notice.

Headers: `id` (event id), `tenant_id`, `type`, `traceparent`. The payload is Avro in
single-object encoding. Delivery is at least once and ordered per key.

To forget a person, it reads `ErasureRequested` on `vivara.privacy.erasure.v1` (group `booking-erasure`) and answers with `PersonErased` on
`vivara.privacy.answer.v1` ([ADR 0017](../../../docs/adr/0017-export-and-erasure.md)).
