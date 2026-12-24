# Runbook: integration

| Symptom | Look at | Do |
| --- | --- | --- |
| Pod does not start | Pod log: Flyway, `issuer-uri` or `audiences` message | Fix the environment in `deploy/components/integration` |
| 503 without a body | `kubectl get pods`: no pod is ready | See the pods' events and logs; the answers return with the first ready pod |
| A key cannot be made or removed (503) | Keycloak, and the roles of its client `integration-service` (`manage-clients`, `view-clients`, `query-clients`) | Restore Keycloak and send the same request again |
| A program gets 401 for its token | Whether the key is still on the page, and whether the centre is suspended | Make a new key, or resume the centre |
| A program gets 403 | The operation in `/openapi.json`, and what the key may do | Only the operations there are open; make a key with the permission |
| A program gets 429 | How often it asks, and whether it asks for each thing one by one | Lists return many at once; the limit is in `deploy/components/<service>/manifests/errors.yaml` |
| A webhook hears nothing | "Sent messages" on the page. Empty: consumer group `integration-news`. Not empty: the result there | Restart what stands still; the result says what the tool answered |
| `address not allowed` | Where the name leads: `dig <name>` | The tool needs a public address |
| Alert `WebhooksNotDelivered` | Metric `vivara_integration_deliveries_total`, and whether the pod reaches the internet (network policy) | Restore it; deliveries wait and are tried again |
| Messages in a `-dlt` topic | Header `kafka_dlt-exception-fqcn` of the message | Fix the cause, then produce the message again to the topic with its headers |
| Canary aborted | `kubectl --context k3d-vivara -n vivara-integration describe analysisrun` | The stable version keeps serving; fix and release again |
| Canary paused, analysis `Inconclusive` | Whether the canary gets requests, and whether `prometheus-stack` and `otel-collector` are on | Restore them or send traffic, then `kubectl argo rollouts promote integration --context k3d-vivara -n vivara-integration` (needs the Argo Rollouts kubectl plugin) |

Configuration comes from the environment: `DB_URL`, `DB_USERNAME`, `DB_PASSWORD`, `KAFKA_BOOTSTRAP_SERVERS`, `OIDC_ISSUER`,
`OIDC_JWKS_URI`, `KEYCLOAK_URL`, `KEYCLOAK_CLIENT_ID`, `KEYCLOAK_CLIENT_SECRET`. `WEBHOOK_TRUSTED_HOSTS` names hosts that may be inside our
network. It is for `webhook-fake` in a local cluster; leave it empty everywhere else.
