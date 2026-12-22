# Runbook: nutrition

| Symptom | Look at | Do |
| --- | --- | --- |
| Pod does not start | Pod log: Flyway, `issuer-uri` or `audiences` message | Fix the environment in `deploy/components/nutrition` |
| 503 without a body | `kubectl get pods`: no pod is ready | See the pods' events and logs; the answers return with the first ready pod |
| 503 on every call | Keycloak and its JWKS address | Restore Keycloak; the service recovers by itself |
| 503 when logging a food, the rest works | Pods of `food-catalog`, and its network policy | Restore the catalog; quick entries and copies need nothing from it |
| "consent needed" although the person agreed | Consumer group `nutrition-consents`; connector status `GET /connectors/identity-outbox/status` on Connect | Restart what stands still; the newest answer counts, so repeats do no harm |
| Changed days missing elsewhere | Connector status: `GET /connectors/nutrition-outbox/status` on Connect | Restart the failed connector task; events wait in the replication slot |
| Messages in `vivara.identity.user.v1-dlt` | Header `kafka_dlt-exception-fqcn` of the message | Fix the cause, then produce the message again to the topic with its headers. Urgent: it may be a consent taken back, and until then this service keeps accepting data |
| Canary aborted | `kubectl --context k3d-vivara -n vivara-nutrition describe analysisrun` | The stable version keeps serving; fix and release again |
| Canary paused, analysis `Inconclusive` | Whether the canary gets requests, and whether `prometheus-stack` and `otel-collector` are on | Restore them or send traffic, then `kubectl argo rollouts promote nutrition --context k3d-vivara -n vivara-nutrition` (needs the Argo Rollouts kubectl plugin) |

Configuration comes from the environment: `DB_URL`, `DB_USERNAME`, `DB_PASSWORD`,
`KAFKA_BOOTSTRAP_SERVERS`, `OIDC_ISSUER`, `OIDC_JWKS_URI`,
`FOOD_CATALOG_URL`.
