# Event catalog: billing

| Event | Topic | Key | Schema | Consumers |
| --- | --- | --- | --- | --- |
| `CreditsAnswered` | `vivara.billing.credit-answer.v1` | booking id | [`credits-answered/v1`](../../../contracts/events/billing/credits-answered/v1/) | `booking` |
| `SubscriptionChanged` | `vivara.billing.subscription.v1` | tenant id | [`subscription-changed/v1`](../../../contracts/events/billing/subscription-changed/v1/) | `tenant` |

It listens to:

| Event | Topic | Group | Why |
| --- | --- | --- | --- |
| `CreditsRequested` | `vivara.booking.credit-request.v1` | `billing-bookings` | Takes the credits of a booking, or gives them back |
| `MembershipChanged` | `vivara.tenant.membership.v1` | `billing-members` | Ends what somebody pays who left the centre |

Repeats are harmless: the state of each booking's payment is kept, and a release is final.

Headers: `id` (event id), `tenant_id`, `type`, `traceparent`. The payload is Avro in
single-object encoding. Delivery is at least once and ordered per key; failed
messages go to the topic with `-dlt` at its end.

To forget a person, it reads `ErasureRequested` on `vivara.privacy.erasure.v1` (group `billing-erasure`) and answers with `PersonErased` on
`vivara.privacy.answer.v1` ([ADR 0017](../../../docs/adr/0017-export-and-erasure.md)).
