#!/usr/bin/env bash
# Creates the Keycloak bootstrap admin secret with a random password, once.
# The password never enters Git. Read it with:
#   kubectl --context k3d-vivara -n vivara-keycloak get secret keycloak-admin \
#     -o jsonpath='{.data.password}' | base64 -d
set -euo pipefail

context=${STACK_CONTEXT:?} namespace=${STACK_NAMESPACE:?}
k() { kubectl --context "$context" "$@"; }

k -n "$namespace" get secret keycloak-admin >/dev/null 2>&1 && exit 0
password=$(head -c 24 /dev/urandom | base64 | tr -d '/+=' | head -c 24)
k -n "$namespace" create secret generic keycloak-admin \
  --from-literal=username=admin --from-literal=password="$password"
