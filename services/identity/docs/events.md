# Event catalog: identity

| Event | Topic | Key | Schema |
| --- | --- | --- | --- |
| `UserRegistered` | `vivara.identity.user.v1` | person id | [`user-registered/v1`](../../../contracts/events/identity/user-registered/v1/) |
| `ConsentGranted` | `vivara.identity.user.v1` | person id | [`consent-granted/v1`](../../../contracts/events/identity/consent-granted/v1/) |
| `ConsentWithdrawn` | `vivara.identity.user.v1` | person id | [`consent-withdrawn/v1`](../../../contracts/events/identity/consent-withdrawn/v1/) |
| `ErasureRequested` | `vivara.privacy.erasure.v1` | person id | [`erasure-requested/v1`](../../../contracts/events/privacy/erasure-requested/v1/) |

Headers: `id` (event id), `tenant_id` (all zeros, the platform), `type`,
`traceparent`. The payload is Avro in single-object encoding. Delivery is at
least once and ordered per person.

Every service with personal data follows `vivara.privacy.erasure.v1` through `platform-privacy` and answers with
`PersonErased` ([schema](../../../contracts/events/privacy/person-erased/v1/)) on `vivara.privacy.answer.v1`, which this service follows.

Consumers: `nutrition`, `photo-analysis`, `video-sessions` and `training` (groups with `-consents` at the end) follow
the consent for health data. They rely on the topic keeping its messages for ever: a new consumer reads all consents.
