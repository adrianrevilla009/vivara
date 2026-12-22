# Runbook: tenant

| Symptom | Look at | Do |
| --- | --- | --- |
| Pod does not start | Pod log: Flyway, `issuer-uri` or `audiences` message | Fix the environment in `deploy/components/tenant` |
| 503 on every call | Keycloak and its JWKS address | Restore Keycloak; the service recovers by itself |
| 503 only when inviting or creating a tenant | The mail server (`SMTP_HOST`) | Restore it and repeat the request with the same `Idempotency-Key`; nothing was stored |
| 503 only when switching tenants | Keycloak, and the secret `keycloak-client` against `keycloak-tenant-service` in `vivara-keycloak` | Restore Keycloak, or run `task stack:up -- tenant` to copy the secret again and `kubectl --context k3d-vivara -n vivara-tenant delete pod -l app.kubernetes.io/name=tenant`, because pods read it when they start |
| Someone keeps old rights elsewhere for more than five minutes | Lag of the consumer group `tenant-token-claims` | It waits while Keycloak is down and catches up by itself |
| Invited person sees `tenant.email-mismatch` | The address of their account and whether it is verified | They sign in with the invited address, or an admin invites the other one |
| Others learn of changes late | Status of the connector `tenant-outbox` on Connect | Restart the failed connector task; events wait in the replication slot |
| Messages in `vivara.tenant.membership.v1-dlt` or `vivara.tenant.tenant.v1-dlt` | Header `kafka_dlt-exception-fqcn` of the message | Fix the cause, then produce the message again to the topic with its headers; repeating is harmless |
| Canary aborted or paused | `kubectl --context k3d-vivara -n vivara-tenant describe analysisrun` | The stable version keeps serving; see the runbook of the reference service |

Configuration comes from the environment: `DB_URL`, `DB_USERNAME`, `DB_PASSWORD`,
`KAFKA_BOOTSTRAP_SERVERS`, `OIDC_ISSUER`, `OIDC_JWKS_URI`, `OIDC_ROOT_ISSUER`,
`OIDC_ROOT_JWKS_URI`, `KEYCLOAK_URL`, `KEYCLOAK_CLIENT_SECRET`, `SMTP_HOST`, `SMTP_PORT`, `APP_URL`.
