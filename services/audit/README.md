# audit

Keeps the immutable record of who did what: changes, and reads of sensitive data.

| Module | Holds |
| --- | --- |
| `domain` | `AuditEntry`, pure Kotlin |
| `application` | `AuditLog` (append, read, read as operator) and its ports |
| `adapters-in` | HTTP controller and Kafka listener |
| `adapters-out` | PostgreSQL and migrations |
| `bootstrap` | Spring wiring, configuration and the runnable application |

- API: [`contracts/openapi/audit/v1.yaml`](../../contracts/openapi/audit/v1.yaml)
- [Architecture note](docs/architecture.md), [event catalog](docs/events.md), [runbook](docs/runbook.md)
- Tests: `./mvnw verify -pl services/audit/bootstrap -am` (needs Docker)
