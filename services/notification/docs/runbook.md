# Runbook: notification

| Symptom | Look at | Do |
| --- | --- | --- |
| Pod does not start | Pod log: Flyway, `issuer-uri`, or the push key | Fix the environment in `deploy/components/notification`; the secret `push-key` comes from `prepare.sh` |
| 503 without a body | `kubectl get pods`: no pod is ready | See the pods' events and logs; the answers return with the first ready pod |
| Alert `MessagesFailed` | `GET /api/notification/v1/root/failed-messages` as an operator: channel and reason | Restore the mail server or the push service, then `POST .../{id}/retry` for each. What is of no use any more is left out by itself |
| Nobody gets mail | Metric `vivara_notification_messages_total` by outcome: `retried` grows | The mail server is down; messages wait and leave by themselves within three hours |
| One person gets nothing | Their preferences and spam folder; whether they opened the web app since they joined | The web app introduces the contact at sign-in |
| One browser gets nothing | Permission for notifications in the browser and the system | Switch push off and on in the web app; a browser that is gone is forgotten |
| No messages about new bookings | Consumer group `notification-bookings`; connector `GET /connectors/booking-outbox/status` on Connect | Restart what stands still; news of classes that have begun call for nothing |
| No messages about appointments | Consumer group `notification-appointments`; connector `GET /connectors/video-sessions-outbox/status` on Connect | Restart what stands still |
| No messages about the chat | Consumer group `notification-conversations`; connector `GET /connectors/chat-outbox/status` on Connect | Restart what stands still |
| Messages in `vivara.booking.booking.v1-dlt`, `vivara.video-sessions.appointment.v1-dlt` or `vivara.chat.conversation.v1-dlt` | Header `kafka_dlt-exception-fqcn` of the message | Fix the cause, then produce the message again to the topic with its headers |
| Canary aborted | `kubectl --context k3d-vivara -n vivara-notification describe analysisrun` | The stable version keeps serving; fix and release again |
| Canary paused, analysis `Inconclusive` | Whether the canary gets requests, and whether `prometheus-stack` and `otel-collector` are on | Restore them or send traffic, then `kubectl argo rollouts promote notification --context k3d-vivara -n vivara-notification` (needs the Argo Rollouts kubectl plugin) |

**Never replace the secret `push-key`** without need: every browser is subscribed with it and would have to
subscribe again.

Configuration comes from the environment: `DB_URL`, `DB_USERNAME`, `DB_PASSWORD`,
`KAFKA_BOOTSTRAP_SERVERS`, `OIDC_ISSUER`, `OIDC_JWKS_URI`, `OIDC_ROOT_ISSUER`, `OIDC_ROOT_JWKS_URI`,
`SMTP_HOST`, `SMTP_PORT`, `APP_URL`, `PUSH_PUBLIC_KEY`, `PUSH_PRIVATE_KEY`.
