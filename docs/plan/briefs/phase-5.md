# Phase 5 briefs

## Step 5.2: billing

Goal: centres sell and are paid, people have credits, centres pay for Vivara.

Acceptance criteria:
1. Card data never reaches the platform; keys that move real money are refused.
2. A webhook with a wrong signature is refused. The same one a second time, or an old
   one late, changes nothing.
3. A paid invoice gives its credits exactly once. Credits run out, and those that run out first
   are spent first.
4. Nobody can change or delete a line of the ledger, not even the service.
5. A refund takes back the credits that are left; a membership gives credits each month until it ends.
6. The comparison with Stripe finds a payment whose message was lost and takes it in.
7. People see only their own credits and invoices, centres only their own sales.

## Step 5.3: tenant

Acceptance criteria:
1. A plan that is paid for sets the limits; when it ends the centre is on `STARTER` again.
   Older news never overwrites newer.

## Step 5.4: booking

Acceptance criteria:
1. A class can cost 0 to 20 credits. Nobody has a seat for good without paying them.
2. Each failure point leaves seats and credits right: credits missing, billing down, the answer lost,
   late or repeated, a cancellation while paying, the class called off, an empty waitlist or a
   next person who cannot pay either.
3. No seat is sold twice while people are declined and move up.

## Step 5.5: web app

Acceptance criteria:
1. Buy, see credits, memberships and invoices, end a membership; the desk gives credits; admins open the
   account, sell, pay back, compare the books and choose a plan.
2. English and Spanish, no axe violations, phone first.

## Step 5.6: exit gate

Acceptance criteria:
1. On k3d a centre opens its account, sells a pack, a client pays and books with it; all messages of
   Stripe are sent again and one is lost; the books still agree.
