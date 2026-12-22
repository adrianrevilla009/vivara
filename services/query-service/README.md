# query-service

Screens that need a view over time or over several services read it here. Today:
the days of somebody's diary with totals, daily goals and averages. It owns no
truth: every table is built from events.

| Module | Holds |
| --- | --- |
| `domain` | Days, targets, and how a period is compared and averaged, pure Kotlin |
| `application` | `FollowNutrition` (from events), `ReadNutrition`, and the ports |
| `adapters-in` | HTTP controller and the listener for nutrition events |
| `adapters-out` | PostgreSQL, outbox (access log only) and migrations |
| `bootstrap` | Spring wiring, configuration and the runnable application |

- API: [`contracts/openapi/query-service/v1.yaml`](../../contracts/openapi/query-service/v1.yaml)
- [Architecture note](docs/architecture.md), [event catalog](docs/events.md), [runbook](docs/runbook.md)
- Design: [ADR 0011](../../docs/adr/0011-nutrition-core.md)
- Tests: `./mvnw verify -pl services/query-service/bootstrap -am` (needs Docker)
