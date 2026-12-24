# Runbook: video-sessions

| Symptom | Look at | Do |
| --- | --- | --- |
| Pod does not start | Pod log: Flyway, `issuer-uri` or `audiences` message | Fix the environment in `deploy/components/video-sessions` |
| Opening a room answers `video-sessions.rooms-away` | Pod of `livekit`: `kubectl --context k3d-vivara -n vivara-livekit get pods` | Restore it; nothing was changed, so the professional can press again. If the pod is healthy, compare the keys (next row) |
| LiveKit answers 401 to the service | Secrets `livekit-key` in both namespaces differ | `task stack:down -- video-sessions`, then `task stack:up -- video-sessions`: it copies the secret and starts new pods, and the database stays. If the secret of `livekit` is new, restart that first: `kubectl --context k3d-vivara -n vivara-livekit rollout restart deploy/livekit` |
| Everybody dropped out and the client cannot come back | The `livekit` pod restarted: rooms live in its memory | The professional presses "Join" again, which makes the room again; then the client joins |
| Both are in, but no picture comes | Port 7881 on the computer: `curl -v telnet://127.0.0.1:7881` | The cluster is older than this port: `task cluster:reset` |
| Rooms stay open | `SELECT id, room_since FROM appointment WHERE room_since IS NOT NULL` as an administrator | They go once LiveKit answers; the schedule tries every minute |
| `video-sessions.consent-needed` although the client agreed | Consumer group `video-sessions-consents` | Restart what stands still |
| Messages in a `-dlt` topic | Header `kafka_dlt-exception-fqcn` of the message | Fix the cause, then produce the message again to the topic with its headers |
| Canary aborted | `kubectl --context k3d-vivara -n vivara-video-sessions describe analysisrun` | The stable version keeps serving; fix and release again |

Configuration comes from the environment: `DB_URL`, `DB_USERNAME`, `DB_PASSWORD`,
`KAFKA_BOOTSTRAP_SERVERS`, `OIDC_ISSUER`, `OIDC_JWKS_URI`, `LIVEKIT_URL`, `LIVEKIT_PUBLIC_URL`,
`LIVEKIT_API_KEY`, `LIVEKIT_API_SECRET`.
