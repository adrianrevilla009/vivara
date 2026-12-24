# integration

Keys, with which programs of a centre use the public API, and webhooks, which tell a centre's tools what happens.

| Module | Holds |
| --- | --- |
| `domain` | `ApiKey` with what it may do, `Webhook`, `Address` and `Delivery` with its pauses; pure Kotlin |
| `application` | `ManageKeys`, `ManageWebhooks`, `TellNews`, `SigningSecret`, and the ports |
| `adapters-in` | HTTP controller, listeners for what other services publish, the schedule |
| `adapters-out` | PostgreSQL with row-level security, clients in Keycloak, and `HttpCaller`, which calls public addresses only |
| `bootstrap` | Spring wiring, configuration and the runnable application |

- API: [`contracts/openapi/integration/v1.yaml`](../../contracts/openapi/integration/v1.yaml), with the messages under `webhooks`
- [How to use it](docs/how-to.md), [architecture note](docs/architecture.md), [event catalog](docs/events.md),
  [runbook](docs/runbook.md)
- Design: [ADR 0018](../../docs/adr/0018-public-api-and-webhooks.md)
- Tests: `./mvnw verify -pl services/integration/bootstrap -am` (needs Docker)
