# tenant

Tenants, the people in them, their roles, and what a plan allows.

| Module | Holds |
| --- | --- |
| `domain` | `Tenant`, `Member`, `Invitation`, `Role`, `Plan`, pure Kotlin |
| `application` | `OperateTenants`, `ManageMembers`, `ManageInvitations`, `JoinTenant`, `ActiveTenant`, `Access` and ports |
| `adapters-in` | HTTP controllers and the listener that keeps tokens in step |
| `adapters-out` | PostgreSQL, outbox, mail, Keycloak and migrations |
| `bootstrap` | Spring wiring, configuration and the runnable application |

- API: [`contracts/openapi/tenant/v1.yaml`](../../contracts/openapi/tenant/v1.yaml)
- [Architecture note](docs/architecture.md), [event catalog](docs/events.md), [runbook](docs/runbook.md)
- Tests: `./mvnw verify -pl services/tenant/bootstrap -am` (needs Docker)
