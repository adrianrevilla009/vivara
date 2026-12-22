# food-catalog

Finds foods and their nutrients per 100 g or 100 ml: global ones, those of a tenant
and those a person added for themselves.

| Module | Holds |
| --- | --- |
| `domain` | `Food`, `Nutrition`, `Barcode`, `Origin`, pure Kotlin |
| `application` | `FindFoods`, `ManageOwnFoods`, `ImportFoods` and ports |
| `adapters-in` | HTTP controller and the listener for loaded foods |
| `adapters-out` | PostgreSQL search, audit entries and migrations |
| `bootstrap` | Spring wiring, configuration and the runnable application |

- API: [`contracts/openapi/food-catalog/v1.yaml`](../../contracts/openapi/food-catalog/v1.yaml)
- [Architecture note](docs/architecture.md), [event catalog](docs/events.md), [runbook](docs/runbook.md)
- Tests: `./mvnw verify -pl services/food-catalog/bootstrap -am` (needs Docker)
