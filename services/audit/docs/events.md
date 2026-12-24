# Event catalog: audit

This service publishes nothing and consumes one stream.

| Event | Topic | Key | Schema | Producers |
| --- | --- | --- | --- | --- |
| `AuditRecorded` | `vivara.audit.entry.v1` | target id | [`audit-recorded/v1`](../../../contracts/events/audit/audit-recorded/v1/) | Services that use `platform-audit`; today `tenant`, `food-catalog`, `data-loader`, `nutrition`, `query-service`, `booking`, `notification`, `billing`, `video-sessions` and `chat` |

Headers: `id` (event id, becomes the entry's id), `tenant_id`, `type`, `traceparent`.
The payload is Avro in single-object encoding. Delivery is at least once; failed
messages go to `vivara.audit.entry.v1-dlt`.
