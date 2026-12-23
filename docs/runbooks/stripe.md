# Runbook: use a test key of Stripe instead of the stand-in (owner)

Without a key a cluster uses `stripe-fake`, which imitates Stripe. With a test key it talks to the
real test mode: no money moves there either. The service refuses live keys.

1. Create a free account at <https://dashboard.stripe.com/register>, stay in the test
   mode or a sandbox, and enable Connect.
2. Copy the secret test key (`sk_test_…`). Better: a restricted key (`rk_test_…`) that may write Accounts,
   Account Links, Checkout Sessions, Subscriptions, Prices, Products and Refunds, and read
   Invoices, Charges and Events.
3. Install the [Stripe CLI](https://docs.stripe.com/stripe-cli) and let it bring the messages to the
   cluster. It prints a signing secret (`whsec_…`); keep it running:

   ```bash
   stripe listen --skip-verify \
     --forward-to https://app.vivara.localhost/api/billing/v1/stripe-events \
     --forward-connect-to https://app.vivara.localhost/api/billing/v1/stripe-events
   ```

4. Write the values into a file outside the repository, and make the secret from it. Messages of
   the platform and of the centres have the same secret here, because the CLI signs both:

   ```bash
   # ~/vivara-stripe.env
   api-key=sk_test_...
   api-base=https://api.stripe.com
   platform-secret=whsec_...
   accounts-secret=whsec_...
   ```

   ```bash
   kubectl --context k3d-vivara -n vivara-billing delete secret stripe --ignore-not-found
   kubectl --context k3d-vivara -n vivara-billing create secret generic stripe \
     --from-env-file="$HOME/vivara-stripe.env"
   kubectl --context k3d-vivara -n vivara-billing delete pod -l app.kubernetes.io/name=billing
   ```

5. Try a purchase with the card
   `4242 4242 4242 4242`, any date to come and any code.
6. Look for differences from the stand-in and note them in its README.

Never commit a key, not even a test key. If one leaks, roll it in the dashboard at once.
