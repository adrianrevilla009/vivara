# Event catalog: photo-analysis

| Event | Topic | Key | Schema | Consumers |
| --- | --- | --- | --- | --- |
| `FoodAnalyzed` | `vivara.photo-analysis.analysis.v1` | analysis id | [`food-analyzed/v1`](../../../contracts/events/photo-analysis/food-analyzed/v1/) | none yet |
| `AnalysisCorrected` | `vivara.photo-analysis.analysis.v1` | analysis id | [`analysis-corrected/v1`](../../../contracts/events/photo-analysis/analysis-corrected/v1/) | none yet |

Both hold numbers about the model (foods, seconds, tokens, cost, how much was corrected), and neither says what
anybody ate or who asked.

It listens to:

| Event | Topic | Group | Why |
| --- | --- | --- | --- |
| `ConsentGranted`, `ConsentWithdrawn` | `vivara.identity.user.v1` | `photo-analysis-consents` | Nothing is kept without the consent for health data |
| `EntitlementsChanged` | `vivara.tenant.tenant.v1` | `photo-analysis-plans` | The plan says how many questions a tenant has |

Repeats are harmless: the newest answer and the newest plan count.

Headers: `id` (event id), `tenant_id`, `type`, `traceparent`. The payload is Avro in
single-object encoding. Delivery is at least once and ordered per key; failed
messages go to the topic with `-dlt` at its end.

To forget a person, it reads `ErasureRequested` on `vivara.privacy.erasure.v1` (group `photo-analysis-erasure`) and answers with `PersonErased` on
`vivara.privacy.answer.v1` ([ADR 0017](../../../docs/adr/0017-export-and-erasure.md)).
