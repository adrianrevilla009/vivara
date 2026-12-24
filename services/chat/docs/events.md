# Event catalog: chat

| Event | Topic | Key | Schema | Consumers |
| --- | --- | --- | --- | --- |
| `MessagesWaiting` | `vivara.chat.conversation.v1` | conversation id | [`messages-waiting/v1`](../../../contracts/events/chat/messages-waiting/v1/) | `notification-conversations` |

It says that messages wait for a person and who wrote, or the name of the group. What was written is not in it.

When somebody who moderates looks at reports or decides, `report.read` (access) and `report.decided` (change) go to
the audit trail: `AuditRecorded` on `vivara.audit.entry.v1`.

It listens to:

| Event | Topic | Group | Why |
| --- | --- | --- | --- |
| `MembershipChanged` | `vivara.tenant.membership.v1` | `chat-members` | Who is staff, and who has left |

Repeats are harmless: only the newest event about a person counts.

Headers: `id` (event id), `tenant_id`, `type`, `traceparent`. The payload is Avro in single-object encoding. Debezium reads
the collection `outbox` from the log of the replica set. Delivery is at least once and ordered per key; failed messages go to
the topic with `-dlt` at its end.

To forget a person, it reads `ErasureRequested` on `vivara.privacy.erasure.v1` (group `chat-erasure`) and answers with `PersonErased` on
`vivara.privacy.answer.v1` ([ADR 0017](../../../docs/adr/0017-export-and-erasure.md)).
