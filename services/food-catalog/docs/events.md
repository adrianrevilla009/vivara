# Event catalog: food-catalog

| Event | Topic | Key | Schema | Consumers |
| --- | --- | --- | --- | --- |
| `AuditRecorded` (`food.shared`, `food.removed`) | `vivara.audit.entry.v1` | food id | [`audit-recorded/v1`](../../../contracts/events/audit/audit-recorded/v1/) | `audit` |

The service publishes no events of its own: nothing needs them (ADR 0011).
