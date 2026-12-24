# Runbook: training

| Symptom | Look at | Do |
| --- | --- | --- |
| Pod does not start | Pod log: Flyway, `issuer-uri` or `audiences` message | Fix the environment in `deploy/components/training` |
| 503 without a body | `kubectl get pods`: no pod is ready | See the pods' events and logs; the answers return with the first ready pod |
| `training.consent-needed` although the person agreed | Consumer group `training-consents` | Restart what stands still |
| Somebody who left is still on a leaderboard | Consumer group `training-members` | The same |
| `training.unreadable-file` for a file that is fine | Its first bytes: `PK` (zip), `.FIT` at the ninth, or XML with `HealthData` or `gpx` | Another kind of file is not read. For one of these, make a small file with the same problem and add it to `HealthFileReaderTest` |
| An import ends with 504 | The size of the file and the speed of the connection: the gateway waits five minutes | Send it again; what arrived was not kept, so nothing is there twice |
| Imports are slow or the pod is killed | Memory of the pod while somebody imports | Files are read as they come; look for a kind of record that is kept instead of summed up |
| Messages in a `-dlt` topic | Header `kafka_dlt-exception-fqcn` of the message | Fix the cause, then produce the message again to the topic with its headers |
| Canary aborted | `kubectl --context k3d-vivara -n vivara-training describe analysisrun` | The stable version keeps serving; fix and release again |
| Canary paused, analysis `Inconclusive` | Whether the canary gets requests, and whether `prometheus-stack` and `otel-collector` are on | Restore them or send traffic, then `kubectl argo rollouts promote training --context k3d-vivara -n vivara-training` (needs the Argo Rollouts kubectl plugin) |

Configuration comes from the environment: `DB_URL`, `DB_USERNAME`, `DB_PASSWORD`,
`KAFKA_BOOTSTRAP_SERVERS`, `OIDC_ISSUER`, `OIDC_JWKS_URI`.
