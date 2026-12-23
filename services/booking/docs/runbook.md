# Runbook: booking

| Symptom | Look at | Do |
| --- | --- | --- |
| Pod does not start | Pod log: Flyway, `issuer-uri` or `audiences` message | Fix the environment in `deploy/components/booking` |
| 503 without a body | `kubectl get pods`: no pod is ready | See the pods' events and logs; the answers return with the first ready pod |
| 503 on every call | Keycloak and its JWKS address | Restore Keycloak; the service recovers by itself |
| New weeks are missing in the timetable | Pod log of the hourly planning | Fix the cause; the next run, or a restart, catches up on all missing weeks |
| One week of a weekly class is missing | Closed days of the place, and other classes in the room or of the instructor | Plan it as a single class at another time or place |
| Booking a popular class is slow | Waiting transactions in `pg_stat_activity` | Requests for one class run one after another; look for a transaction that stays open |
| Someone removed still has places | Consumer group `booking-members`; connector `GET /connectors/tenant-outbox/status` on Connect | Restart what stands still; repeats do no harm |
| No messages about bookings | Connector status: `GET /connectors/booking-outbox/status` on Connect | Restart the failed connector task; events wait in the replication slot |
| Messages in `vivara.tenant.membership.v1-dlt` | Header `kafka_dlt-exception-fqcn` of the message | Fix the cause, then produce the message again to the topic with its headers |
| Bookings with credits are declined after two minutes | Is `billing` up? Consumer groups `billing-bookings` and `booking-payments` | Restore it; people book again, and nothing was taken from them |
| Canary aborted | `kubectl --context k3d-vivara -n vivara-booking describe analysisrun` | The stable version keeps serving; fix and release again |
| Canary paused, analysis `Inconclusive` | Whether the canary gets requests, and whether `prometheus-stack` and `otel-collector` are on | Restore them or send traffic, then `kubectl argo rollouts promote booking --context k3d-vivara -n vivara-booking` (needs the Argo Rollouts kubectl plugin) |

Configuration comes from the environment: `DB_URL`, `DB_USERNAME`, `DB_PASSWORD`,
`KAFKA_BOOTSTRAP_SERVERS`, `OIDC_ISSUER`, `OIDC_JWKS_URI`.
