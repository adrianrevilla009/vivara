#!/usr/bin/env bash
# A centre is paid through a stand-in for Stripe, credits pay for a class, webhooks
# come twice or never, and a purchase is paid back (phase 5 exit gate).
# Usage: commerce.sh     needs the web app, tenant, identity, booking, billing and stripe-fake
set -euo pipefail
# shellcheck source=lib.sh
source "$(dirname "${BASH_SOURCE[0]}")/lib.sh"

say "a payment in browsers"
head -c 24 /dev/urandom | base64 | tr -d '/+=\n' >"$work/password"
(cd "$(dirname "${BASH_SOURCE[0]}")/../../web" &&
  OPERATOR_PASSWORD=$(password_of operator) PERSON_PASSWORD=$(cat "$work/password") \
    npx playwright test commerce --config playwright.cluster.config.ts --trace off)

say "without a token nobody sees credits, and nobody else speaks for Stripe"
answer=$(http -o /dev/null -w '%{http_code}' "$app/api/billing/v1/me/credits")
[[ $answer == 401 ]] || fail "credits answered $answer without a token"
answer=$(http -o /dev/null -w '%{http_code}' -H 'Content-Type: application/json' \
  -H "Stripe-Signature: t=$(date +%s),v1=$(printf 0%.0s {1..64})" -d '{"id":"evt_1","type":"invoice.paid"}' \
  "$app/api/billing/v1/stripe-events")
[[ $answer == 400 ]] || fail "a message with a wrong signature was answered with $answer"
