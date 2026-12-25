# Event catalog: nutrition

| Event | Topic | Key | Schema | Consumers |
| --- | --- | --- | --- | --- |
| `DiaryDayChanged` | `vivara.nutrition.diary.v1` | person id | [`diary-day-changed/v1`](../../../contracts/events/nutrition/diary-day-changed/v1/) | `query-service` |
| `TargetChanged` | `vivara.nutrition.target.v1` | person id | [`target-changed/v1`](../../../contracts/events/nutrition/target-changed/v1/) | `query-service` |

Reads of a diary go to the audit log as `diary.read` (access).

It listens to `ConsentGranted` and `ConsentWithdrawn` on `vivara.identity.user.v1`
(group `nutrition-consents`) and keeps the newest answer about `HEALTH_DATA`.

Headers: `id` (event id), `tenant_id`, `type`, `traceparent`. The payload is Avro in
single-object encoding. Delivery is at least once and ordered per key; for one day,
or one starting date of a target, the highest `revision` counts.

To forget a person, it reads `ErasureRequested` on `vivara.privacy.erasure.v1` (group `nutrition-erasure`) and answers with `PersonErased` on
`vivara.privacy.answer.v1` ([ADR 0017](../../../docs/adr/0017-export-and-erasure.md)).
