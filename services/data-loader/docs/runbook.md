# Runbook: data-loader

| Symptom | Look at | Do |
| --- | --- | --- |
| Pod does not start | Pod log: Flyway, `issuer-uri` or `audiences` message | Fix the environment in `deploy/components/data-loader` |
| 503 without a body | `kubectl get pods`: no pod is ready | See the pods' events and logs; the answers return with the first ready pod |
| 503 on every call | Keycloak and its JWKS address | Restore Keycloak; the service recovers by itself |
| A load is `FAILED` | `failure` in `GET /v1/root/loads`, and the pod log | A 404 means the source moved its file: put the new address in `vivara.feeds` (`application.yaml`). Otherwise start it again; it goes on from what is staged |
| A load is `INTERRUPTED` | Pod restarts and evictions (`/tmp` above 2 GiB, memory) | Start it again |
| Many records rejected | `GET /v1/root/loads/{id}/rejected` | Some are normal (products without energy). If nearly all are, the source changed its format: adapt `adapters-out` |
| Loaded foods missing in the catalog | Connector status: `GET /connectors/data-loader-outbox/status` on Connect; consumer group `food-catalog-import` | Restart the failed connector task; events wait in the replication slot |
| Canary aborted | `kubectl --context k3d-vivara -n vivara-data-loader describe analysisrun` | The stable version keeps serving; fix and release again |
| Canary paused, analysis `Inconclusive` | Whether the canary gets requests, and whether `prometheus-stack` and `otel-collector` are on | Restore them or send traffic, then `kubectl argo rollouts promote data-loader --context k3d-vivara -n vivara-data-loader` (needs the Argo Rollouts kubectl plugin) |

Configuration comes from the environment: `DB_URL`, `DB_USERNAME`, `DB_PASSWORD`,
`KAFKA_BOOTSTRAP_SERVERS`, `OIDC_ISSUER`, `OIDC_JWKS_URI`, `OIDC_ROOT_ISSUER`,
`OIDC_ROOT_JWKS_URI`.

## Start a load

With an access token of the operators' realm:

```bash
curl --request POST https://app.vivara.localhost/api/data-loader/v1/root/loads \
  --header "Authorization: Bearer $TOKEN" --header "Idempotency-Key: $(uuidgen)" \
  --json '{"source": "USDA"}'
```

USDA publishes in April and October under new addresses; change them in
`application.yaml` and load again. A schedule is off by default
(`vivara.schedule.loads`).
