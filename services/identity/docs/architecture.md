# Architecture note: identity

```mermaid
flowchart LR
  person[signed-in person] -->|PUT /v1/me| manage[ManagePeople]
  person -->|PUT /v1/me/consents/...| manage
  manage -->|one transaction| db[(person, decision, outbox)]
  db -->|write-ahead log| debezium --> topic[[vivara.identity.user.v1]]
```

- **Nobody registers here.** Keycloak creates accounts; the first call of a
  person writes a row and publishes `UserRegistered`, exactly once.
- **Decisions are append only.** The last one per purpose counts, and a yes to an
  older text does not hold for the current one. A trigger refuses changes.
- **Rows belong to a person.** They carry the platform's tenant id, and row-level
  security goes by `app.person_id` (ADR 0010).
- **Other services** follow the events and never ask this one.

## Threats

| Threat | Answer |
| --- | --- |
| Reading or changing somebody else's consents | The person comes from the validated token only; row-level security by person |
| Denying or inventing a consent later | Append-only record with version and time (the table `decision`, not the audit trail) |
| Consent to a text nobody saw | The client names the version it showed; only the current one is accepted |
| Personal data in events or logs | Ids, purposes and versions only |
