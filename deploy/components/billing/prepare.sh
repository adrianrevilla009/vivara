#!/usr/bin/env bash
# Database and credentials, and signed images only (ADR 0006).
set -euo pipefail
context=${STACK_CONTEXT:?} namespace=${STACK_NAMESPACE:?}
scripts=$(cd "$(dirname "${BASH_SOURCE[0]}")/../../../tools/scripts" && pwd)

kubectl --context "$context" label namespace "$namespace" vivara.io/policy=enforce --overwrite
"$scripts/service-data.sh" database billing

# Without a test key of Stripe the stand-in takes its place. To use a key, create the
# secret first (docs/runbooks/stripe.md); it is never replaced here.
if ! kubectl --context "$context" -n "$namespace" get secret stripe >/dev/null 2>&1; then
  secret_of() {
    kubectl --context "$context" -n vivara-stripe get secret webhooks -o jsonpath="{.data.$1}" | base64 -d
  }
  platform=$(secret_of platform-secret) accounts=$(secret_of accounts-secret)
  kubectl --context "$context" -n "$namespace" create secret generic stripe --from-env-file=/dev/stdin <<EOF
api-key=sk_test_stand_in
api-base=http://stripe-fake.vivara-stripe.svc:8080
platform-secret=$platform
accounts-secret=$accounts
EOF
fi
