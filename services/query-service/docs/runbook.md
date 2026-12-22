# Runbook: query-service

| Symptom | Look at | Do |
| --- | --- | --- |
| Pod does not start | Pod log: Flyway, `issuer-uri` or `audiences` message | Fix the environment in `deploy/components/query-service` |
| 503 without a body | `kubectl get pods`: no pod is ready | See the pods' events and logs; the answers return with the first ready pod |
| 503 on every call | Keycloak and its JWKS address | Restore Keycloak; the service recovers by itself |
| Days or targets missing or old | Consumer group `query-service-nutrition`; connector status `GET /connectors/nutrition-outbox/status` on Connect | Restart what stands still; the highest revision counts, so repeats do no harm |
| Messages in `vivara.nutrition.diary.v1-dlt` or `vivara.nutrition.target.v1-dlt` | Header `kafka_dlt-exception-fqcn` of the message | Fix the cause, then produce the message again to the topic with its headers |
| Days older than a week are missing, after the service was off or its database was lost | The topics keep seven days | There is no backup yet, and `nutrition` cannot publish old days again (`docs/plan/state.md`, Known problems). A day comes back when it is changed |
| Canary aborted | `kubectl --context k3d-vivara -n vivara-query-service describe analysisrun` | The stable version keeps serving; fix and release again |
| Canary paused, analysis `Inconclusive` | Whether the canary gets requests, and whether `prometheus-stack` and `otel-collector` are on | Restore them or send traffic, then `kubectl argo rollouts promote query-service --context k3d-vivara -n vivara-query-service` (needs the Argo Rollouts kubectl plugin) |

Configuration comes from the environment: `DB_URL`, `DB_USERNAME`, `DB_PASSWORD`,
`KAFKA_BOOTSTRAP_SERVERS`, `OIDC_ISSUER`, `OIDC_JWKS_URI`.
