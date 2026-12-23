#!/usr/bin/env bash
# The secrets that sign webhooks; billing gets a copy (its prepare.sh).
set -euo pipefail
context=${STACK_CONTEXT:?} namespace=${STACK_NAMESPACE:?}
if ! kubectl --context "$context" -n "$namespace" get secret webhooks >/dev/null 2>&1; then
  kubectl --context "$context" -n "$namespace" create secret generic webhooks --from-env-file=/dev/stdin \
    <<<"platform-secret=whsec_$(openssl rand -hex 24)"$'\n'"accounts-secret=whsec_$(openssl rand -hex 24)"
fi
