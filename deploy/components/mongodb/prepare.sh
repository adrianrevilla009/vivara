#!/usr/bin/env bash
# The administrator, and the key that members of a replica set know each other by: random, and
# in a Kubernetes secret only.
set -euo pipefail
context=${STACK_CONTEXT:?} namespace=${STACK_NAMESPACE:?}
k() { kubectl --context "$context" -n "$namespace" "$@"; }
random() { head -c 96 /dev/urandom | base64 | tr -d '/+=\n' | head -c "$1"; }

if ! k get secret mongodb >/dev/null 2>&1; then
  k create secret generic mongodb --from-env-file=/dev/stdin <<<"username=admin"$'\n'"password=$(random 32)"$'\n'"key=$(random 100)"
fi
