# How to connect a tool

An administrator opens "Other tools" in the app. All operations are described in `https://app.vivara.localhost/openapi.json`, which
tools such as Bruno or Postman can import.

## Call the API

Make a key, choose what it may do, and keep the two values. In the local cluster:

```bash
token=$(curl -s https://auth.vivara.localhost/realms/vivara/protocol/openid-connect/token \
  -d grant_type=client_credentials -d "client_id=$CLIENT_ID" --data-urlencode "client_secret=$CLIENT_SECRET" | jq -r .access_token)

curl -s https://app.vivara.localhost/api/booking/v1/locations -H "Authorization: Bearer $token"

curl -s https://app.vivara.localhost/api/booking/v1/locations -H "Authorization: Bearer $token" \
  -H "Idempotency-Key: $(uuidgen)" -H "Content-Type: application/json" \
  -d '{"name": "North", "timeZone": "Europe/Madrid"}'
```

- A token works for five minutes. Ask for a new one then, not for each request.
- Send the same `Idempotency-Key` again when an answer is lost: nothing happens twice.
- The keys of a centre may make 120 requests a minute to each service. After that the answer is 429, and `Retry-After` says how many
  seconds to wait.
- Every error has a `code` that does not change.

## Hear what happens

Add a webhook with an `https` address, and keep the secret. Answer with any 2xx within ten seconds, and do the work afterwards.

Check every message before you believe it:

```js
import { createHmac, timingSafeEqual } from 'node:crypto'

function isGenuine(headers, body, secret) {
  const { 'webhook-id': id, 'webhook-timestamp': at, 'webhook-signature': signature } = headers
  if (Math.abs(Date.now() / 1000 - Number(at)) > 300) return false
  const key = Buffer.from(secret.replace('whsec_', ''), 'base64')
  const expected = `v1,${createHmac('sha256', key).update(`${id}.${at}.${body}`).digest('base64')}`
  return signature.length === expected.length && timingSafeEqual(Buffer.from(signature), Buffer.from(expected))
}
```

`body` is the text as it arrived, before it is parsed. The libraries of [Standard Webhooks](https://www.standardwebhooks.com) do the same.

- A message can come twice, with the same `webhook-id`. Remember the ids that you have seen.
- Messages can come in another order. Of two about the same booking, the one with the higher `revision` counts.
- What does not arrive is tried again after 1, 5 and 30 minutes, and after 2, 6 and 16 hours. After three days without any success
  the webhook is switched off, and the page shows it.
