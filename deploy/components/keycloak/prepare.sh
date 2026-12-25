#!/usr/bin/env bash
# Creates Keycloak's database and, once, at random, the passwords of its
# bootstrap admin, of the demo user, of the demo operator and of the clients that
# the tenant and the integration service use. They never enter Git. Read one with:
#   kubectl --context k3d-vivara -n vivara-keycloak get secret keycloak-demo \
#     -o jsonpath='{.data.password}' | base64 -d
set -euo pipefail

context=${STACK_CONTEXT:?} namespace=${STACK_NAMESPACE:?}
k() { kubectl --context "$context" "$@"; }

# account <secret> <username>
# Keycloak stores these in its database when it first starts, so the originals
# live next to the database: `stack:down` removes only the copies.
account() {
  local password
  if ! k -n vivara-postgres get secret "$1" >/dev/null 2>&1; then
    password=$(head -c 24 /dev/urandom | base64 | tr -d '/+=' | head -c 24)
    k -n vivara-postgres create secret generic "$1" --from-env-file=/dev/stdin <<<"username=$2"$'\n'"password=$password"
  fi
  k -n vivara-postgres get secret "$1" -o json |
    jq '{apiVersion, kind, type, data, metadata: {name: .metadata.name}}' |
    k -n "$namespace" apply -f -
}

account keycloak-admin admin
account keycloak-demo demo
account keycloak-operator operator
account keycloak-tenant-service tenant-service
account keycloak-integration-service integration-service
"$(dirname "${BASH_SOURCE[0]}")/../../../tools/scripts/service-data.sh" database keycloak --no-events
