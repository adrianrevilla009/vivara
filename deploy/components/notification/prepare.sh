#!/usr/bin/env bash
# Database and credentials, and signed images only (ADR 0006).
set -euo pipefail
context=${STACK_CONTEXT:?} namespace=${STACK_NAMESPACE:?}
scripts=$(cd "$(dirname "${BASH_SOURCE[0]}")/../../../tools/scripts" && pwd)

kubectl --context "$context" label namespace "$namespace" vivara.io/policy=enforce --overwrite
"$scripts/service-data.sh" database notification

# The key browsers know this platform by (VAPID). A new one would end every subscription.
if ! kubectl --context "$context" -n "$namespace" get secret push-key >/dev/null 2>&1; then
  key=$(openssl genpkey -algorithm EC -pkeyopt ec_paramgen_curve:P-256)
  # The public key ends with its point: 65 bytes.
  public=$(openssl pkey -pubout -outform DER <<<"$key" | tail -c 65 | base64 -w 0 | tr '+/' '-_' | tr -d '=')
  private=$(openssl pkcs8 -topk8 -nocrypt -outform DER <<<"$key" | base64 -w 0)
  kubectl --context "$context" -n "$namespace" create secret generic push-key --from-env-file=/dev/stdin \
    <<<"public=$public"$'\n'"private=$private"
fi
