# Architecture note: query-service

```mermaid
flowchart LR
  days[[vivara.nutrition.diary.v1]] --> listener[NutritionListener]
  targets[[vivara.nutrition.target.v1]] --> listener
  listener --> db[(nutrition_day, nutrition_target)]
  person -->|GET /v1/nutrition/days| api[NutritionController] --> uc[ReadNutrition] --> db
```

- **The highest revision wins.** An event carries a whole day or target, so events
  twice or out of order do no harm and no list of handled events is kept.
- **Days without entries are left out**: nothing logged is not nothing eaten. An
  average counts, for each nutrient, only the days that know it.
- **A little behind**: a change takes a moment to arrive. The screen of a day reads
  the nutrition service itself; only views over time read here.
- **Built from what the topics still hold**, seven days by default: they carry health
  data, so they do not keep it for ever. The service runs from the start of
  `nutrition`. Older days of a lost database cannot be rebuilt yet: there is no backup,
  and `nutrition` has no way to publish them again.

## Threats

| Threat | Answer |
| --- | --- |
| Staff or other members see somebody's days | Row-level security on tenant and person, for reading and writing |
| Nobody knows who read health data | Each read is in the access log, without dates or amounts |
| Health data in logs | No payloads logged; an event that cannot be used is reported without its content |
| Data that outlives an erasure | These tables are part of it ([ADR 0017](../../../docs/adr/0017-export-and-erasure.md)) |
| Expensive reads | At most 366 days at once |
