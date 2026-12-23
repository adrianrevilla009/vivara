# Runbook: photo-analysis

| Symptom | Look at | Do |
| --- | --- | --- |
| Pod does not start: "Claude needs an API key" | Secret `model` | [Choose a model](../../../docs/runbooks/food-model.md) |
| Pod does not start | Pod log: Flyway, `issuer-uri` or `audiences` message | Fix the environment in `deploy/components/photo-analysis` |
| Every question ends with `NO_ANSWER` | Pod log: `did not answer: …`; then the pod of `ollama` or `model-fake` | 404 means that the model was not fetched: `kubectl --context k3d-vivara -n vivara-ollama exec statefulset/ollama -- ollama pull <MODEL_NAME>` |
| Questions wait for minutes | `SELECT count(*), min(next_at) FROM job` as an administrator | One question at a time is normal on a processor. Lasting queues need a graphics card or another model |
| Every question ends with `BUDGET` | `dollars-per-month` in the secret `model`; `SELECT sum(spent) FROM usage_month` (millionths of a dollar) | Raise the budget or wait for the next month (UTC) |
| `photo-analysis.consent-needed` although somebody agreed | Consumer group `photo-analysis-consents` | Restart what stands still |
| A paid plan still has 100 questions | Consumer group `photo-analysis-plans`; connector `tenant-outbox` | Restart what stands still |
| Messages in a `-dlt` topic | Header `kafka_dlt-exception-fqcn` of the message | Fix the cause, then produce the message again to the topic with its headers |
| Canary aborted | `kubectl --context k3d-vivara -n vivara-photo-analysis describe analysisrun` | The stable version keeps serving; fix and release again |

Configuration comes from the environment: `DB_URL`, `DB_USERNAME`, `DB_PASSWORD`,
`KAFKA_BOOTSTRAP_SERVERS`, `OIDC_ISSUER`, `OIDC_JWKS_URI`, `MODEL_PROVIDER`, `MODEL_URL`, `MODEL_NAME`,
`MODEL_DOLLARS_PER_MONTH`, `CLAUDE_API_KEY`, `CLAUDE_DOLLARS_PER_MILLION_IN`, `CLAUDE_DOLLARS_PER_MILLION_OUT`.
