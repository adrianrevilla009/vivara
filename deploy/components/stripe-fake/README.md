# stripe-fake

Stands in for Stripe on clusters and in tests that have no test key. It keeps
everything in memory: a restart forgets all accounts and payments, and centres that had
an account before can no longer sell. Use a new centre then.

It knows the calls that billing makes (accounts, account links, checkout sessions,
subscriptions, invoices, charges, refunds, prices), answers a repeated idempotency
key with the first answer, and sends signed webhooks, again and again until they are
taken. `https://pay.vivara.localhost` has its pages: checkout, onboarding, invoices.

What billing asks for is also checked against Stripe's own `stripe-mock`, so
the two cannot drift apart unnoticed (`StripeTest`). What it is no proof of: how the
real Stripe behaves. `docs/runbooks/stripe.md` says how to use a test key instead.

## Controls for tests

Inside the cluster only; the gateway does not route them.

| Call | Effect |
| --- | --- |
| `POST /_test/renew/<subscription>[?fails]` | A month passes; with `fails` the card is refused |
| `POST /_test/end/<subscription>` | Stripe gives up on a subscription |
| `POST /_test/pay-silently/<session>` | Somebody pays and no message is sent |
| `POST /_test/refund/<payment intent>` | Somebody pays back at Stripe itself |
| `POST /_test/replay` | Sends every message again, newest first |
| `GET /_test/events` | Every message so far |
| `GET /_test/taken` | How often each of them was answered with a success |
