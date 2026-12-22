# Runbook: audit

| Symptom | Look at | Do |
| --- | --- | --- |
| Pod does not start | Pod log: Flyway, `issuer-uri` or `audiences` message | Fix the environment in `deploy/components/audit` |
| 503 on every call | Keycloak and its JWKS address | Restore Keycloak; the service recovers by itself |
| Entries missing | Outbox connector of the service that reports them; consumer group `audit-entries` | Restart the failed connector task; events wait in the replication slot |
| Messages in `vivara.audit.entry.v1-dlt` | Header `kafka_dlt-exception-fqcn` of the message | Fix the cause, then produce the message again to the topic with its headers; known ids are ignored |
| Canary aborted or paused | `kubectl --context k3d-vivara -n vivara-audit describe analysisrun` | The stable version keeps serving; see the runbook of the reference service |

Configuration comes from the environment: `DB_URL`, `DB_USERNAME`, `DB_PASSWORD`,
`KAFKA_BOOTSTRAP_SERVERS`, `OIDC_ISSUER`, `OIDC_JWKS_URI`, `OIDC_ROOT_ISSUER`,
`OIDC_ROOT_JWKS_URI`.
