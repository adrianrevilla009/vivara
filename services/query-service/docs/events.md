# Event catalog: query-service

It publishes no event of its own; reads go to the audit log as `diary.read` (access).

It listens (group `query-service-nutrition`) to `DiaryDayChanged` on
`vivara.nutrition.diary.v1` and `TargetChanged` on `vivara.nutrition.target.v1`.
See the [catalog of nutrition](../../nutrition/docs/events.md).
