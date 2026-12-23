# ADR 0013: Commerce

- Status: accepted
- Date: 2026-12-23
- Deciders: Claude Code (approval delegated by the owner)

## Context

Phase 5 lets centres sell packs and memberships, lets credits pay for classes, and
charges centres for Vivara. The plan fixes Stripe in test mode, Connect, a credits ledger
and a saga between booking and payment. It leaves open where card data goes, which
account a payment belongs to, how messages from Stripe are trusted, and who leads the saga.
No test key of Stripe exists yet.

## Decision

- **People pay on pages of Stripe** (hosted Checkout, hosted onboarding and invoices). No card
  data reaches the platform.
- **A payment belongs to the centre** (Connect, direct charges on the centre's account). The
  centre pays the fees of Stripe, Stripe bears losses of the account, and the platform keeps 1%.
- **A webhook only says where to look.** Its signature is checked, its id is kept, and then the
  object is read again from Stripe. The messages of one centre are taken in one after another, and
  Stripe is read inside that turn, so whoever writes last also read last. So the order of messages
  does not matter, a repeated one changes nothing, and nothing in a message is believed. The platform
  and the connected accounts sign with different secrets, and each secret only proves messages of its own kind.
- **One plan per centre.** When two people pay for a plan at the same time, the first subscription
  stays and the other one is stopped at Stripe at once.
- **Credits come from paid invoices only**, never from the return to the shop. Packs create an
  invoice too, so one rule covers packs and memberships. The id of a lot of credits is calculated
  from its invoice, so the same invoice cannot give credits twice.
- **The ledger is append-only**, and a trigger in PostgreSQL enforces it. A balance is the sum of its
  lines. Credits that run out first are spent first.
- **The books are compared with Stripe on request**: paid invoices that were missed are taken in,
  and what still differs is named.
- **Booking leads the saga.** It takes the seat first (`PAYING`), asks billing for the credits, and
  books when they were taken (`BOOKED`) or gives the seat to the next in line (`DECLINED`). After two
  minutes without an answer it gives up and asks billing to release them. Whoever moved up from the
  waitlist is asked for again until the class begins, so a pause of billing does not empty the list. A release is final: a
  payment that arrives after it takes nothing, or is undone. Every message may come twice.
- **Who waits pays only when a seat comes free.** Then the payment starts, and the hour to
  say no begins with the seat.
- **A centre's plan follows its subscription.** Billing publishes `SubscriptionChanged` and the
  tenant service applies the limits. While Stripe tries a failed payment again, the plan holds.
- **Keys that move real money are refused** by the service until the owner decides otherwise.
- **A stand-in for Stripe** (`stripe-fake`) serves tests and clusters without a key. What
  billing sends is also checked against `stripe-mock`, Stripe's own server that knows its API.

## Alternatives considered

- Destination charges: the platform would be the merchant, answer for refunds and disputes,
  and need far more legal ground.
- Taking credits before the seat: a full class would then need a refund for most requests.
- Billing leads the saga: it would have to know classes and waitlists.
- A balance column: fast, but nobody can say how it came to be what it is.
- Reading Stripe before the transaction: shorter transactions, but two messages at once could store
  the older state last. The turn is per centre, waits five seconds at most, and Stripe sends again.
- Trusting the content of a webhook: a late message would bring back an old state.

## Consequences

Nothing here has run against the real test mode of Stripe. The
[runbook](../runbooks/stripe.md) says how to do that, and it has to happen before anybody relies on it.
A person sees `PAYING` for a moment. While billing is down, classes that cost credits cannot be
booked; free ones can. Taxes, coupons, direct debit and partial refunds are not covered. When a pack
was paid back and its spent credits return through a cancelled class, they stay with the person. A second plan that is stopped may have been paid
already: the operator pays it back by hand (runbook). While a new version of the booking service is rolled out,
the old one does not know classes with a price; see the runbook before the first priced class.
