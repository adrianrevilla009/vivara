# Architecture note: audit

```mermaid
flowchart LR
  services[services that use platform-audit, today tenant] --> topic[[vivara.audit.entry.v1]]
  topic --> listener[AuditRecordedListener] --> log[AuditLog] --> table[(audit_entry)]
  admin[tenant admin] -->|GET /v1/entries| log
  operator -->|GET /v1/root/entries| log
```

- **It consumes only.** Services write entries through their outbox in the
  transaction of the change; this service publishes nothing, so it has no
  replication slot.
- **Once**: the event id is the key of the entry, so a redelivery changes nothing.
- **Append only**: no update or delete policy, and a trigger that refuses both.
  The table's owner could remove the trigger; moving entries to write-once
  storage is a question for real production.
- **Operators are seen**: each operator call adds an `audit.read` entry to the
  trail it reads, where the tenant's admin finds it.

## Threats

| Threat | Answer |
| --- | --- |
| Reading another tenant's trail | Tenant only from the validated token; row-level security |
| A customer posing as operator | Operators have their own issuer, checked at the gateway and in the service |
| Rewriting history | Trigger and policies in the database; no code path |
| Forged entries | Kafka accepts Vivara namespaces only |
| Personal data that must be erased later | Entries hold ids and settings, never names or addresses |
