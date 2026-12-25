# identity

The people who use the app and what they agreed to. Names and addresses stay in
Keycloak; this service knows ids only.

| Module | Holds |
| --- | --- |
| `domain` | `Purpose`, `Decision`, `Consent` and `Erasure`, pure Kotlin |
| `application` | `ManagePeople`, `EraseAccounts` and ports |
| `adapters-in` | HTTP controller |
| `adapters-out` | PostgreSQL, outbox and migrations |
| `bootstrap` | Spring wiring, configuration and the runnable application |

- API: [`contracts/openapi/identity/v1.yaml`](../../contracts/openapi/identity/v1.yaml)
- [Architecture note](docs/architecture.md), [event catalog](docs/events.md), [runbook](docs/runbook.md)
- Tests: `./mvnw verify -pl services/identity/bootstrap -am` (needs Docker)

To put a new text in force, change it in the translations of the web app
and raise its version in `Purpose` and in `web/src/api/identity.ts`, in one
change: everybody is asked again, and earlier answers stay on record.
