# webhook-fake

Stands in for a tool of a tenant, so that webhooks can be tried without a public address. A webhook with the
address `http://webhook-fake.vivara-webhook-fake.svc:8080/<any name>` reaches it. It is the only address inside
our network that the integration service calls.

| Call | Effect |
| --- | --- |
| `POST /<name>` | Keeps the message and answers 200. The first message to a name that begins with `shaky` gets a 500 |
| `GET /_test/<name>` | The messages to that name, with their headers |
