# Runbook: reference

| Symptom | Look at | Do |
| --- | --- | --- |
| Pod does not start | Pod log: Flyway, `issuer-uri` or `audiences` message | Fix the environment in `deploy/components/reference` |
| 503 on every call | Keycloak and its JWKS address | Restore Keycloak; the service recovers by itself |
| New items missing in the list | Connector status: `GET /connectors/reference-outbox/status` on Connect; consumer group `reference-item-view` | Restart the failed connector task; events wait in the replication slot |
| Messages in `vivara.reference.item.v1-dlt` | Header `kafka_dlt-exception-fqcn` of the message | Fix the cause, then produce the message again to the topic with its headers; the inbox ignores duplicates |
| Canary aborted | `kubectl -n vivara-reference describe analysisrun` | The stable version keeps serving; fix and release again |

Configuration comes from the environment: `DB_URL`, `DB_USERNAME`, `DB_PASSWORD`,
`KAFKA_BOOTSTRAP_SERVERS`, `OIDC_ISSUER`, `OIDC_JWKS_URI`.
