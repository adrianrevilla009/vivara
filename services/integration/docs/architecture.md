# Architecture note: integration

```mermaid
flowchart LR
  admin[administrator] -->|keys, webhooks| api[controller] --> uc[use cases]
  uc -->|one client for each key| keycloak
  uc --> db[(PostgreSQL)]
  topics[[members, bookings, appointments]] --> listeners -->|one delivery for each webhook| db
  schedule -->|every five seconds| tell[TellNews] --> db
  tell -->|signed, public addresses only| tool[tool of the centre]
  program[program of the centre] -->|client id and secret| keycloak
  program -->|token with key_of| gateway -->|at most 120 a minute| others[tenant, booking, billing]
```

- **A key** is saved first and becomes a client in Keycloak after the commit. When the answer is lost, the same request gives the
  same key and secret. A key that Keycloak does not know opens nothing, and can be removed.
- **A delivery** is claimed for two minutes, sent outside of any transaction, and noted. A crash in between sends it again. For one webhook they go
  one after the other, and different webhooks do not wait for each other for longer than one call.
- **A removed webhook** takes its deliveries with it.
- **Deliveries** are kept for seven days, because they name people by id.

## Threats

| Threat | Answer |
| --- | --- |
| An address inside our network, or a name that turns into one | The name is looked up here, only public addresses are accepted, and the connection goes to the one that was checked; no redirects; a network policy |
| Learning about our network from answers | Only the status or a word is kept, never a body or a detail |
| A program that does more than it should | Closed by default (`@OpenToKeys`), permissions of the key, tenant from the token |
| A key that gives itself more rights | Keys cannot call this service |
| A program that floods the API | Limit at the gateway for each tenant, from a claim and not from what the caller says |
| A tool that is slow or answers without end | Ten seconds for all of it; six calls at once |
| Somebody else speaks to the tool | HMAC over id, time and body with a secret of the webhook |
| A stolen key | The administrator removes it; its last token ends within five minutes; the audit trail says what it did |
| Personal data in messages and logs | Messages have ids and no names; nothing of a body or an address is logged |
