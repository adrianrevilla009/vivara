# Runbook: identity

| Symptom | Look at | Do |
| --- | --- | --- |
| Pod does not start | Pod log: Flyway, `issuer-uri` or `audiences` message | Fix the environment in `deploy/components/identity` |
| 503 on every call | Keycloak and its JWKS address | Restore Keycloak; the service recovers by itself |
| Others learn of a consent late | Status of the connector `identity-outbox` on Connect | Restart the failed connector task; events wait in the replication slot |
| Everybody is asked for consent again | Whether a version in `Purpose` was raised | Expected after a new text; otherwise roll back |
| Nobody can agree, 409 `identity.outdated-text` | The version in `Purpose` against the one in `web/src/api/identity.ts` | Deploy the web app that shows the current text |
| Canary aborted or paused | `kubectl --context k3d-vivara -n vivara-identity describe analysisrun` | The stable version keeps serving; see the runbook of the reference service |

Configuration comes from the environment: `DB_URL`, `DB_USERNAME`, `DB_PASSWORD`,
`KAFKA_BOOTSTRAP_SERVERS`, `OIDC_ISSUER`, `OIDC_JWKS_URI`.
