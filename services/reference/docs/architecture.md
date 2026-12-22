# Architecture note: reference

```mermaid
flowchart LR
  client -->|POST /v1/items| api[ItemController] --> uc[RegisterItemHandler]
  uc -->|one transaction| db[(item, outbox, idempotency_key)]
  db -->|write-ahead log| debezium --> topic[[vivara.reference.item.v1]]
  topic --> listener[ItemRegisteredListener] --> view[(item_view, inbox)]
  client -->|GET /v1/items| view
```

- **Commands** run once per tenant, user and `Idempotency-Key`. The item, its
  event and the key commit together.
- **Queries**: one item is read from the aggregate (consistent), the list from
  the projection (a moment behind).
- **Tenancy**: the tenant comes from the token, binds the transaction, and
  row-level security hides everything else.

## Threats

| Threat | Answer |
| --- | --- |
| Reading another tenant's data | Tenant only from the validated token; row-level security; a foreign id is a 404 |
| Forged or misdirected token | Signature, issuer, audience and expiry checked at the gateway and in the service |
| Replayed or duplicated command | Idempotency key bound to user and request |
| Forged event | Kafka accepts Vivara namespaces only; events carry no more rights than their tenant |
| Personal data in logs | No payloads logged; database errors leave out row values |
