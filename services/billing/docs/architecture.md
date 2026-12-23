# Architecture note: billing

```mermaid
flowchart LR
  person -->|buys| shop[ShopController] -->|page to pay on| person
  shop --> stripe[(Stripe)]
  person -->|pays| stripe
  stripe -->|signed message| hook[StripeController] --> news[TakeNews]
  news -->|reads the object again| stripe
  news -->|one transaction| db[(purchase, invoice, ledger, outbox)]
  booking[[vivara.booking.credit-request.v1]] --> settle[SettleBookings] --> db
  db -->|write-ahead log| debezium --> out[[vivara.billing.credit-answer.v1, vivara.billing.subscription.v1]]
```

- **A message only says where to look.** After its signature is checked the object is read from Stripe,
  so late and repeated messages lead to the same books.
- **Credits come from paid invoices.** The id of the lot is calculated from the invoice.
- **The ledger only grows.** A trigger refuses changes and deletions; the balance is the sum of the lines.
- **A person's credits change one at a time**, so two bookings cannot spend the same credit.
- **What Stripe says is read and stored in turns.** `Work.withProvider` lets one message, comparison or
  change of a tenant in at a time, and only there Stripe may be asked inside a transaction. Otherwise
  two messages at once could leave the older state. Whoever waits five seconds gives up and is asked again.
- **All other calls to Stripe happen outside of transactions** and carry an idempotency key, so a retry after
  a crash does not charge or pay back twice.
- **A payment for a booking and its release** are one row with a state. Released is final.

## Threats

| Threat | Answer |
| --- | --- |
| Forged message of Stripe | HMAC signature with a time limit; two secrets, for the platform and for the centres' accounts |
| A centre's account speaks about another centre | The account of the message has to be the one of the tenant it is about |
| Card data leaks | It never comes here: Checkout, onboarding and invoices are pages of Stripe |
| Somebody returns to the shop without paying | The return changes nothing; only a paid invoice does |
| Real money moves by mistake | A live key stops the start of the service |
| Staff give themselves credits | Needs `credits:manage`, and the audit log names who gave what to whom |
| Purchases of another person or centre | Own data by the token; row-level security on every table |
| Key of Stripe leaks | From a secret into the environment, never logged; [how to change it](../../../docs/runbooks/stripe.md) |
