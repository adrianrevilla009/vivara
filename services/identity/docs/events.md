# Event catalog: identity

| Event | Topic | Key | Schema |
| --- | --- | --- | --- |
| `UserRegistered` | `vivara.identity.user.v1` | person id | [`user-registered/v1`](../../../contracts/events/identity/user-registered/v1/) |
| `ConsentGranted` | `vivara.identity.user.v1` | person id | [`consent-granted/v1`](../../../contracts/events/identity/consent-granted/v1/) |
| `ConsentWithdrawn` | `vivara.identity.user.v1` | person id | [`consent-withdrawn/v1`](../../../contracts/events/identity/consent-withdrawn/v1/) |

Headers: `id` (event id), `tenant_id` (all zeros, the platform), `type`,
`traceparent`. The payload is Avro in single-object encoding. Delivery is at
least once and ordered per person.

Consumers: `nutrition`, `photo-analysis` and `video-sessions` (groups `nutrition-consents`, `photo-analysis-consents` and
`video-sessions-consents`) follow the consent for health data. They rely on the topic keeping its messages for ever: a new consumer reads all consents.
