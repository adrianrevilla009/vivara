# Runbook: billing

| Symptom | Look at | Do |
| --- | --- | --- |
| Pod does not start: "only takes keys of the test mode" | Secret `stripe`, `api-key` | Use a test key; live keys are refused on purpose ([how](../../../docs/runbooks/stripe.md)) |
| Pod does not start | Pod log: Flyway, `issuer-uri` or `audiences` message | Fix the environment in `deploy/components/billing` |
| Somebody paid and has no credits | "Check the books" in the app, or `POST /v1/reconciliations` | It takes in what was missed. If it stays: the webhook log of Stripe |
| Stripe reports failed webhooks with 400 | Secrets `platform-secret` and `accounts-secret`; the clock of the node | Copy the signing secrets again and restart the pods |
| Stripe reports failed webhooks with 503 | Pod log: Stripe or the database did not answer | Nothing: Stripe sends them again for three days |
| `billing.provider-away` for everybody | <https://status.stripe.com>, or the pod of `stripe-fake` | Wait; purchases can be tried again with no harm |
| The comparison names `MISSING_THERE` | Was `stripe-fake` restarted? It forgets everything | On a local cluster reset it; with a real key look for the invoice in the dashboard |
| The comparison names `AMOUNT` or `CREDITS` | The invoice at Stripe and the lines of the ledger for it | Never change the ledger. Give or take credits with a new line |
| Classes stay on "Taking your credits" and are declined after two minutes | Consumer groups `billing-bookings` and `booking-payments`; connectors `billing-outbox` and `booking-outbox` on Connect | Restart what stands still; late answers do no harm |
| A plan was paid and the limits stay low | Consumer group `tenant-plans`; connector `billing-outbox` | Restart what stands still |
| Messages in a `-dlt` topic | Header `kafka_dlt-exception-fqcn` of the message | Fix the cause, then produce the message again to the topic with its headers |
| Canary aborted | `kubectl --context k3d-vivara -n vivara-billing describe analysisrun` | The stable version keeps serving; fix and release again |

Configuration comes from the environment: `DB_URL`, `DB_USERNAME`, `DB_PASSWORD`,
`KAFKA_BOOTSTRAP_SERVERS`, `OIDC_ISSUER`, `OIDC_JWKS_URI`, `APP_URL`, `STRIPE_API_KEY`,
`STRIPE_API_BASE`, `STRIPE_PLATFORM_SECRET`, `STRIPE_ACCOUNTS_SECRET`.
