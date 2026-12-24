# Runbook: identity

| Symptom | Look at | Do |
| --- | --- | --- |
| Pod does not start | Pod log: Flyway, `issuer-uri` or `audiences` message | Fix the environment in `deploy/components/identity` |
| 503 on every call | Keycloak and its JWKS address | Restore Keycloak; the service recovers by itself |
| Others learn of a consent late | Status of the connector `identity-outbox` on Connect | Restart the failed connector task; events wait in the replication slot |
| Everybody is asked for consent again | Whether a version in `Purpose` was raised | Expected after a new text; otherwise roll back |
| Nobody can agree, 409 `identity.outdated-text` | The version in `Purpose` against the one in `web/src/api/identity.ts` | Deploy the web app that shows the current text |
| Alert `ErasuresLate` | In the database `identity`: `SELECT round, asked_at, answered FROM erasure WHERE finished_at IS NULL` against `vivara.erasure.services` | The service that is missing in `answered` is down or its group `<service>-erasure` failed: see its dead letters `vivara.privacy.erasure.v1-dlt`. Once it runs, it is asked again within an hour. On a laptop that does not run all services this never ends, which is harmless |
| A database came back from a backup | Whether everybody who was erased since is being erased again: `SELECT person_id, round, asked_at, finished_at FROM erasure ORDER BY requested_at DESC` | `task restore` begins them again by itself, from the wishes in Kafka ([runbook](../../../docs/runbooks/backups.md)). By hand: `UPDATE erasure SET round = 1, asked_at = now() - interval '2 hours', answered = '{}', finished_at = NULL WHERE person_id = '<id>'` as the superuser |
| Canary aborted or paused | `kubectl --context k3d-vivara -n vivara-identity describe analysisrun` | The stable version keeps serving; see the runbook of the reference service |

Configuration comes from the environment: `DB_URL`, `DB_USERNAME`, `DB_PASSWORD`,
`KAFKA_BOOTSTRAP_SERVERS`, `OIDC_ISSUER`, `OIDC_JWKS_URI`.
