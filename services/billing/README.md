# billing

What a centre sells and is paid for, the credits of its people, and what it pays for Vivara.
Stripe holds the money and the cards; this service keeps the books.

| Module | Holds |
| --- | --- |
| `domain` | Products, purchases, the `Wallet` with its ledger, subscriptions, plans and the comparison of books, pure Kotlin |
| `application` | `SellProducts`, `KeepCredits`, `RunAccount`, `SettleBookings`, `TakeNews`, `CheckBooks`, and the ports |
| `adapters-in` | HTTP controllers, the webhook of Stripe, listeners and the schedule for credits that run out |
| `adapters-out` | PostgreSQL, outbox, migrations and the calls to Stripe |
| `bootstrap` | Spring wiring, configuration and the runnable application |

- API: [`contracts/openapi/billing/v1.yaml`](../../contracts/openapi/billing/v1.yaml)
- [Architecture note](docs/architecture.md), [event catalog](docs/events.md), [runbook](docs/runbook.md)
- Design: [ADR 0013](../../docs/adr/0013-commerce.md); test key: [runbook](../../docs/runbooks/stripe.md)
- Tests: `./mvnw verify -pl services/billing/bootstrap -am` (needs Docker). `StripeTest` checks
  every call against `stripe-mock`; `BillingServiceTest` runs against the stand-in of
  [`stripe-fake`](../../deploy/components/stripe-fake).
