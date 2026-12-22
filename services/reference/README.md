# reference

Registers sample items and lists them, nothing more; what matters is the path a
change takes. New services start as a copy of this shape (`task service:new`).

| Module | Holds |
| --- | --- |
| `domain` | The `Item` aggregate and its rules, pure Kotlin |
| `application` | Use cases (`RegisterItemHandler`, `ProjectItemHandler`, `ItemQueries`) and ports |
| `adapters-in` | HTTP controller and Kafka listener |
| `adapters-out` | PostgreSQL, outbox and migrations |
| `bootstrap` | Spring wiring, configuration and the runnable application |

- API: [`contracts/openapi/reference/v1.yaml`](../../contracts/openapi/reference/v1.yaml)
- [Architecture note](docs/architecture.md), [event catalog](docs/events.md), [runbook](docs/runbook.md)
- Tests: `./mvnw verify -pl services/reference/bootstrap -am` (needs Docker)
