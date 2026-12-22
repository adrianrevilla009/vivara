#!/usr/bin/env bash
# Database and credentials, the client it changes accounts with, and signed images only (ADR 0006).
set -euo pipefail
context=${STACK_CONTEXT:?} namespace=${STACK_NAMESPACE:?}
scripts=$(cd "$(dirname "${BASH_SOURCE[0]}")/../../../tools/scripts" && pwd)

kubectl --context "$context" label namespace "$namespace" vivara.io/policy=enforce --overwrite
"$scripts/service-data.sh" database tenant
# Keycloak made the secret; a pod can only read those of its own namespace.
kubectl --context "$context" -n vivara-keycloak get secret keycloak-tenant-service -o json |
  jq '{apiVersion, kind, type, data, metadata: {name: "keycloak-client"}}' |
  kubectl --context "$context" -n "$namespace" apply -f -
