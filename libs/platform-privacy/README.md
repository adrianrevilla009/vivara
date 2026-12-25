# platform-privacy

What a service owes the people it knows (ADR 0017).

- Declare a bean of `ErasableData` and the service answers `GET /v1/me/data` with everything it holds about the signed-in
  person, erases them when `vivara.privacy.erasure.v1` asks for it, and says so through its outbox. A service that keeps
  what it has declares `PersonalData` only.
- `PersonalTables` builds one from SQL: a query for each section of the export, the statements that erase, and what
  has to happen before (`Farewell`, for example leaving a waitlist so that the next person moves up).
- `PrivacyMessages` writes and reads the two events.

The tables need `allow_whole_person(table, column)` from `classpath:db/platform`. A test with `PersonTraces` of
`platform-testing` proves that no table was forgotten. Add the service to `vivara.erasure.services` of `identity`,
to `PARTS` in `web/src/api/your-data.ts`, and the two operations to its contract.
