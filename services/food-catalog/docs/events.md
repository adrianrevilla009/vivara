# Event catalog: food-catalog

| Event | Topic | Key | Schema | Consumers |
| --- | --- | --- | --- | --- |
| `AuditRecorded` (`food.shared`, `food.removed`) | `vivara.audit.entry.v1` | food id | [`audit-recorded/v1`](../../../contracts/events/audit/audit-recorded/v1/) | `audit` |

It listens to:

| Event | Topic | Consumer group | Schema | Producer |
| --- | --- | --- | --- | --- |
| `FoodsLoaded` | `vivara.data-loader.foods.v1` | `food-catalog-import` | [`foods-loaded/v1`](../../../contracts/events/data-loader/foods-loaded/v1/) | `data-loader` |

Batches may arrive twice or in any order: a food is written only by a load newer
than the one it came from. Foods that break a rule of the catalog are left out and
named in the log; messages that cannot be read go to `vivara.data-loader.foods.v1-dlt`.

The service publishes no events of its own: nothing needs them (ADR 0011).

To forget a person, it reads `ErasureRequested` on `vivara.privacy.erasure.v1` (group `food-catalog-erasure`) and answers with `PersonErased` on
`vivara.privacy.answer.v1` ([ADR 0017](../../../docs/adr/0017-export-and-erasure.md)).
