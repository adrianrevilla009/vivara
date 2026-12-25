# Event catalog: training

| Event | Topic | Key | Schema | Consumers |
| --- | --- | --- | --- | --- |
| `WorkoutLogged` | `vivara.training.workout.v1` | person id | [`workout-logged/v1`](../../../contracts/events/training/workout-logged/v1/) | none yet |
| `RecordSet` | `vivara.training.workout.v1` | person id | [`record-set/v1`](../../../contracts/events/training/record-set/v1/) | none yet |

They say that there is a workout or a record, and not what it was: no weight, no time, no note.

It listens to:

| Event | Topic | Group | Why |
| --- | --- | --- | --- |
| `ConsentGranted`, `ConsentWithdrawn` | `vivara.identity.user.v1` | `training-consents` | Everything people write here is health data |
| `MembershipChanged` | `vivara.tenant.membership.v1` | `training-members` | Whoever leaves has no programs and is on no leaderboard |

Repeats are harmless: the newest decision and the newest membership count.

Headers: `id` (event id), `tenant_id`, `type`, `traceparent`. The payload is Avro in single-object encoding. Delivery
is at least once and ordered per key; failed messages go to the topic with `-dlt` at its end.

To forget a person, it reads `ErasureRequested` on `vivara.privacy.erasure.v1` (group `training-erasure`) and answers with `PersonErased` on
`vivara.privacy.answer.v1` ([ADR 0017](../../../docs/adr/0017-export-and-erasure.md)).
