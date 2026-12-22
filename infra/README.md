# Azure infrastructure (described, never applied)

Terraform for the Azure estate Vivara would run on. It is checked on every
change and **never applied**: there is no backend, no credentials, and Claude
Code's settings deny `terraform apply` and `destroy`. So it costs nothing.

| Path | Contents |
| --- | --- |
| `modules/network` | Virtual network, node and private-endpoint subnets, private DNS |
| `modules/observability` | Log Analytics workspace with a daily cap |
| `modules/registry` | Container registry, private when a private endpoint is given |
| `modules/key-vault` | Key Vault behind a private endpoint, role-based access, audited |
| `modules/aks` | Private AKS: Entra sign-in, workload identity, Cilium, Azure Policy |
| `modules/platform` | Composes the modules into one environment |
| `envs/dev`, `envs/prod` | The values that differ |
| `tests/mocks` | Mocked Azure responses for `terraform test` |

Run `task iac:check` (tools: `task tools:install:iac`). It checks the format,
validates, lints with tflint and Trivy, and tests against a mocked provider.
A mock proves the wiring and the rules written in the tests; it does not prove
that Azure would accept the values.

Known gaps, to close before anyone applies this:

- Registry and key vault names are unique across Azure; they need a suffix if
  the plain name is taken.
- Audit logs share the workspace and its daily cap, so a burst of other logs
  could cut them off until the next day.
- The cluster audit log uses `kube-audit-admin`, which leaves out reads. It is
  much cheaper, but reads of Kubernetes Secrets are not recorded.
- Container logs are not collected by Azure Monitor; the plan sends them
  through the OpenTelemetry Collector.

The remaining modules of the plan (PostgreSQL, Event Hubs, Cosmos DB, storage,
ingress, policy assignments) arrive with the component that needs them.
