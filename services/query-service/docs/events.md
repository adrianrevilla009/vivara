# Event catalog: query-service

It publishes no event of its own; reads go to the audit log as `diary.read` (access).

It listens (group `query-service-nutrition`) to `DiaryDayChanged` on
`vivara.nutrition.diary.v1` and `TargetChanged` on `vivara.nutrition.target.v1`.
See the [catalog of nutrition](../../nutrition/docs/events.md).

To forget a person, it reads `ErasureRequested` on `vivara.privacy.erasure.v1` (group `query-service-erasure`) and answers with `PersonErased` on
`vivara.privacy.answer.v1` ([ADR 0017](../../../docs/adr/0017-export-and-erasure.md)).
