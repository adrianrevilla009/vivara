# Phase 5: Commerce

Exit gate: webhook replays are harmless; the ledger reconciles with Stripe test
data; saga compensation is tested for each failure point.

Briefs: [`briefs/phase-5.md`](briefs/phase-5.md). Design:
[ADR 0013](../adr/0013-commerce.md).

## Steps

- [x] Step 5.1: phase plan and ADR 0013
- [x] Step 5.2: billing: products, purchases, credits ledger, memberships, invoices, webhooks, plans
- [x] Step 5.3: tenant: the plan follows the subscription
- [x] Step 5.4: booking: the saga with credits
- [x] Step 5.5: web app: shop, credits at the desk, sales and plan
- [x] Step 5.6: end-to-end journey and exit gate

## Exit gate

| Criterion | Evidence |
| --- | --- |
| Webhook replays are harmless | [`e2e` run](https://github.com/adrianrevilla009/vivara/actions/runs/51331480441/job/158579532446), job "commerce end to end": every message is sent again twice, before and after a refund, and the credits stay the same. `ShopTest` in `services/billing/application`: a paid invoice brings its credits once, however often and in whatever order the news comes |
| The ledger reconciles with Stripe test data | Same run: a payment whose message was lost is found by the comparison and taken in, then the books agree, also after a refund. **The data came from our stand-in**, and Stripe's own `stripe-mock` checks the form of the calls. Stripe's real test mode was never asked, because that needs a key of the owner ([runbook](../runbooks/stripe.md)) |
| Saga compensation is tested for each failure point | `PaymentsTest` in `services/booking/application` and `SettleBookingsTest` in `services/billing/application`: credits missing, billing away, an answer that is late or comes twice, a release that overtakes the request, a cancellation while paying, a class called off, a next person who cannot pay. The run shows two of them in a browser: no credits, no place, and credits that come back |

## Left out on purpose

VAT and invoices that meet Spanish law, coupons and gift cards, SEPA direct debit, partial refunds,
payouts, pausing a membership, family accounts, a cost forecast. The feature catalog keeps them.
