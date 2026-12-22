# nutrition

What people eat and want to eat: a food diary with meals and daily totals, daily
targets and recipes. Nobody but the person sees it, not even the staff of their
tenant; only recipes can be shared, by staff.

| Module | Holds |
| --- | --- |
| `domain` | Nutrients, diary entries, totals of a day, targets and recipes, pure Kotlin |
| `application` | `KeepDiary` (log, change, copy, remove, read), `KeepTargets`, `KeepRecipes`, `FollowConsents`, and the ports |
| `adapters-in` | HTTP controllers and the listener for consents |
| `adapters-out` | PostgreSQL, outbox, migrations and the client of the food catalog |
| `bootstrap` | Spring wiring, configuration and the runnable application |

- API: [`contracts/openapi/nutrition/v1.yaml`](../../contracts/openapi/nutrition/v1.yaml)
- [Architecture note](docs/architecture.md), [event catalog](docs/events.md), [runbook](docs/runbook.md)
- Design: [ADR 0011](../../docs/adr/0011-nutrition-core.md)
- Tests: `./mvnw verify -pl services/nutrition/bootstrap -am` (needs Docker). Totals are compared with
  `domain/src/test/resources/reference_days.py`, a calculation that shares no code with the service.
