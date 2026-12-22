# Runbook: food-catalog

| Symptom | Look at | Do |
| --- | --- | --- |
| Pod does not start | Pod log: Flyway, `issuer-uri` or `audiences` message | Fix the environment in `deploy/components/food-catalog` |
| 503 without a body | `kubectl get pods`: no pod is ready | See the pods' events and logs; the answers return with the first ready pod |
| 503 on every call | Keycloak and its JWKS address | Restore Keycloak; the service recovers by itself |
| Search is slow | `EXPLAIN` as in `FoodStoreTest`: the plan has to name `global_food_words` | `ANALYZE global_food`; check that the policy `read` is still a plain `true` |
| Loaded foods missing | Lag of the consumer group `food-catalog-import`; warnings "Left out" in the log; `vivara.data-loader.foods.v1-dlt` | Wait for the lag to go; fix the rule or the loader and load again |
| Audit entries missing | Connector status: `GET /connectors/food-catalog-outbox/status` on Connect | Restart the failed connector task; events wait in the replication slot |
| Canary aborted | `kubectl --context k3d-vivara -n vivara-food-catalog describe analysisrun` | The stable version keeps serving; fix and release again |
| Canary paused, analysis `Inconclusive` | Whether the canary gets requests, and whether `prometheus-stack` and `otel-collector` are on | Restore them or send traffic, then `kubectl argo rollouts promote food-catalog --context k3d-vivara -n vivara-food-catalog` (needs the Argo Rollouts kubectl plugin) |

Configuration comes from the environment: `DB_URL`, `DB_USERNAME`, `DB_PASSWORD`,
`KAFKA_BOOTSTRAP_SERVERS`, `OIDC_ISSUER`, `OIDC_JWKS_URI`.
