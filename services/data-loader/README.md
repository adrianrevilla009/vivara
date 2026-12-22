# data-loader

Reads foods from open databases, checks them and sends what is new or changed to
the [food catalog](../food-catalog/). Operators start a load; nobody else uses it.

| Module | Holds |
| --- | --- |
| `domain` | What a loaded food must look like (`LoadedFood`) and a run with its tally |
| `application` | `LoadFoods`: stage everything, then send the changes |
| `adapters-in` | HTTP controller for operators, schedule |
| `adapters-out` | Downloads, the format of each source, PostgreSQL, outbox and migrations |
| `bootstrap` | Spring wiring, configuration and the runnable application |

| Source | Licence | Loaded |
| --- | --- | --- |
| USDA FoodData Central (Foundation, SR Legacy, Branded) | CC0 | yes |
| Open Food Facts, products sold in Spain | ODbL 1.0, attribution and share-alike | yes |
| BEDCA, AESAN | Permission to reuse is not settled ([ADR 0011](../../docs/adr/0011-nutrition-core.md)) | no |

- API: [`contracts/openapi/data-loader/v1.yaml`](../../contracts/openapi/data-loader/v1.yaml)
- [Architecture note](docs/architecture.md), [event catalog](docs/events.md), [runbook](docs/runbook.md)
- Tests: `./mvnw verify -pl services/data-loader/bootstrap -am` (needs Docker)
