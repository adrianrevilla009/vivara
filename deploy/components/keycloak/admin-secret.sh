#!/usr/bin/env bash
# Creates the passwords of the Keycloak bootstrap admin and of the realm's demo
# user, once, at random. They never enter Git. Read one with:
#   kubectl --context k3d-vivara -n vivara-keycloak get secret keycloak-demo \
#     -o jsonpath='{.data.password}' | base64 -d
set -euo pipefail

context=${STACK_CONTEXT:?} namespace=${STACK_NAMESPACE:?}
k() { kubectl --context "$context" "$@"; }

# account <secret> <username>
account() {
  k -n "$namespace" get secret "$1" >/dev/null 2>&1 && return 0
  local password
  password=$(head -c 24 /dev/urandom | base64 | tr -d '/+=' | head -c 24)
  k -n "$namespace" create secret generic "$1" --from-env-file=/dev/stdin <<<"username=$2"$'\n'"password=$password"
}

account keycloak-admin admin
account keycloak-demo demo
