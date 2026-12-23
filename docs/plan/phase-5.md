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
- [ ] Step 5.6: end-to-end journey and exit gate

## Left out on purpose

VAT and invoices that meet Spanish law, coupons and gift cards, SEPA direct debit, partial refunds,
payouts, pausing a membership, family accounts, a cost forecast. The feature catalog keeps them.
