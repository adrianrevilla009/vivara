# platform-audit

`AuditTrail.record(AuditRecord(...))` writes who did what to what. Give it the
service's outbox, and call it in the transaction of the change:

```kotlin
AuditTrail(time) { outbox.append(OutboxEvent(it.id, it.tenantId, it.stream, it.key, it.type, it.payload)) }
```

The audit service consumes the entries (`contracts/events/audit/`). They are
immutable, so `details` holds ids and settings, never names or addresses.
