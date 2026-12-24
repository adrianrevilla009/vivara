# Runbook: chat

| Symptom | Look at | Do |
| --- | --- | --- |
| Pod does not start | Pod log: `MONGODB_URI`, `issuer-uri` or `audiences` message | Fix the environment in `deploy/components/chat` |
| 503 on every call | `kubectl --context k3d-vivara -n vivara-mongodb get pods` | Restore MongoDB. The app keeps what was written and sends it again for some minutes |
| 503, and MongoDB runs | `kubectl --context k3d-vivara -n vivara-mongodb logs mongodb-0`: it has no primary | Delete the pod `mongodb-0`. If the replica set was never begun: `STACK_CONTEXT=k3d-vivara STACK_NAMESPACE=vivara-mongodb tools/scripts/document-data.sh replica-set` |
| Messages arrive only after a minute | Pod log: the change stream; the gateway's route needs `timeouts: {request: 0s}` | It starts again by itself; until then the app asks once a minute |
| `chat.too-many-streams` | Somebody has many tabs open | Nothing: the others still ask once a minute |
| No mails about messages | Connector: `GET /connectors/chat-outbox/status` on Connect; consumer group `notification-conversations` | Restart the failed task |
| The connector says that its place in the log is gone | It was off longer than the log of MongoDB reaches back | `task stack:down -- chat`, then `task stack:up -- chat`. Mails of that time are not sent; the messages are all there |
| Messages in a `-dlt` topic | Header `kafka_dlt-exception-fqcn` of the message | Fix the cause, then produce the message again to the topic with its headers |
| A report waits for ever | It is about the only administrator, who cannot decide about themselves | Make somebody else an administrator |
| Canary aborted | `kubectl --context k3d-vivara -n vivara-chat describe analysisrun` | The stable version keeps serving; fix and release again |
| Canary paused, analysis `Inconclusive` | Whether the canary gets requests (the stream does not count), and whether `prometheus-stack` and `otel-collector` are on | Restore them or send traffic, then `kubectl argo rollouts promote chat --context k3d-vivara -n vivara-chat` (needs the Argo Rollouts kubectl plugin) |

Configuration comes from the environment: `MONGODB_URI`, `KAFKA_BOOTSTRAP_SERVERS`, `OIDC_ISSUER`, `OIDC_JWKS_URI`.
