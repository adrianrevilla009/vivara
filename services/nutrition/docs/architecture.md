# Architecture note: nutrition

```mermaid
flowchart LR
  person -->|POST /v1/diary/.../entries| api[DiaryController] --> uc[KeepDiary]
  uc -->|the person's own token| catalog[food-catalog]
  uc -->|one transaction| db[(diary_day, diary_entry, outbox)]
  db -->|write-ahead log| debezium --> topic[[vivara.nutrition.diary.v1]]
  people[[vivara.identity.user.v1]] --> listener[ConsentListener] --> consent[(health_consent)]
  uc -->|agreed?| consent
```

- **Entries copy the nutrients** of a food, per 100 g or 100 ml. A correction in
  the catalog changes no past day, and reading a day needs no other service.
- **Totals** are sums of exact amounts, rounded once at the end. A nutrient that
  some entries say nothing about is marked `incomplete`.
- **One day changes one at a time**: each change first writes the row of the day,
  which locks it and counts a revision. The event carries the whole day.
- **Dates** are the person's local dates and stored as such; no time zone moves an entry.
- **Consent**: without `HEALTH_DATA` nothing is added or changed. Reading and
  removing always work. A consent takes a moment to arrive from the identity service.

## Threats

| Threat | Answer |
| --- | --- |
| Staff or other members read a diary | Row-level security on tenant and person; a foreign id is a 404 |
| Health data without a legal basis | Consent, and the version of its text, checked in the same transaction as the change |
| Nobody knows who read a diary | Each read is in the access log, without dates or foods |
| Seeing foods of others through this service | The catalog is asked with the person's own token |
| Health data in logs or messages | No payloads logged; database errors leave out row values. The topic does hold day totals: erasure has to cover it (phase 9) |
| Numbers that exhaust the memory | Amounts bounded before any arithmetic |
| Replayed or duplicated command | Idempotency key bound to person and request |
