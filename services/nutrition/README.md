# nutrition

What people eat: a food diary with meals and daily totals. Nobody but the person
sees it, not even the staff of their tenant.

| Module | Holds |
| --- | --- |
| `domain` | Nutrients, diary entries and the totals of a day, pure Kotlin |
| `application` | `KeepDiary` (log, change, copy, remove, read), `FollowConsents`, and the ports |
| `adapters-in` | HTTP controller and the listener for consents |
| `adapters-out` | PostgreSQL, outbox, migrations and the client of the food catalog |
| `bootstrap` | Spring wiring, configuration and the runnable application |

- API: [`contracts/openapi/nutrition/v1.yaml`](../../contracts/openapi/nutrition/v1.yaml)
- [Architecture note](docs/architecture.md), [event catalog](docs/events.md), [runbook](docs/runbook.md)
- Design: [ADR 0011](../../docs/adr/0011-nutrition-core.md)
- Tests: `./mvnw verify -pl services/nutrition/bootstrap -am` (needs Docker). Totals are compared with
  `domain/src/test/resources/reference_days.py`, a calculation that shares no code with the service.
