# Learning note: Phase 5, Commerce

## What was built

- `billing`: products, purchases, a credits ledger, memberships, invoices, plans for centres, webhooks,
  refunds and a comparison of the books.
- The saga between `booking` and `billing`: seat first, then credits.
- `stripe-fake`: a stand-in for Stripe, so that everything runs without a key.

## Concepts

- **A saga is a transaction that you undo by hand.** Two services have two databases, so no
  rollback covers both. Each step has its opposite: a seat is given back, credits are released.
  One side leads and remembers how far it got; here that is booking.
- **Order the steps by what is hardest to undo.** Taking a seat back hurts nobody within seconds. Money
  that moves twice does. So the seat comes first.
- **No answer is an answer too.** Billing may be down, or its reply may be lost. After two minutes booking
  gives up and says "release". If the payment arrives later, the release already stands and wins.
- **A webhook is a knock at the door, not a letter.** It may come twice, late or in the wrong order,
  and anybody can send one. The signature says who knocks. What is true is read from Stripe again.
- **A ledger is never corrected, only continued.** Nobody edits a line; a mistake is answered with
  another line. The balance can always be explained.
- **The id is the lock.** The lot of credits gets its id from the invoice, so a second attempt
  meets a primary key instead of a rule that somebody may forget.
- **Reconciliation assumes that you missed something.** Good code still loses messages. Comparing two
  books on a schedule or on request finds what no test can.
- **Append-only is a rule for the database.** The service promises not to change the ledger; the trigger
  makes it true for everybody with a password as well.
- **A stand-in proves your code, not the world.** `stripe-fake` can fail on command, which the real Stripe
  does not. But it behaves as its author believes Stripe does. `stripe-mock`, made by Stripe, checks
  that the calls have the right form. Only a run with a real test key closes the rest of the gap.

## Try it locally

1. `task stack:up -- billing`, `task stack:up -- booking`, `task stack:up -- web`.
2. As an admin open "Sales and plan", open an account and add a pack.
3. As a client buy it under "Packs and memberships" and book a class that costs credits.
4. `kubectl --context k3d-vivara -n vivara-stripe exec deploy/stripe-fake -- node -e
   'fetch("http://localhost:8080/_test/replay", {method: "POST"})'` sends every message again.
   Nothing changes.
