#!/usr/bin/env bash
# People get into a tenant by invitation, their tokens open nothing else, and
# their accounts survive a restart of Keycloak (phase 2 exit gate).
# Usage: invitations.sh     needs the web app, tenant, identity and audit services
set -euo pipefail
# shellcheck source=lib.sh
source "$(dirname "${BASH_SOURCE[0]}")/lib.sh"

# forward <service> <port>: around the gateway, straight to the service.
forward() {
  k -n "vivara-$1" port-forward "service/$1-stable" "$2:8080" >/dev/null &
  eventually 30 curl -s -o /dev/null "http://127.0.0.1:$2/" || fail "$1 cannot be reached directly"
}
forward tenant 18081
forward audit 18082
forward identity 18083

say "an operator, an administrator and a client in browsers"
head -c 24 /dev/urandom | base64 | tr -d '/+=\n' >"$work/password"
(cd "$(dirname "${BASH_SOURCE[0]}")/../../web" &&
  OPERATOR_PASSWORD=$(k -n vivara-keycloak get secret keycloak-operator -o jsonpath='{.data.password}' | base64 -d) \
    PERSON_PASSWORD=$(cat "$work/password") PEOPLE_FILE="$work/people.json" \
    TENANT_DIRECT=http://127.0.0.1:18081 AUDIT_DIRECT=http://127.0.0.1:18082 \
    IDENTITY_DIRECT=http://127.0.0.1:18083 \
    npx playwright test invitations --config playwright.cluster.config.ts --trace off)

say "the account and its tenant survive a restart of Keycloak"
k -n vivara-keycloak rollout restart deployment/keycloak
k -n vivara-keycloak rollout status deployment/keycloak --timeout=300s
eventually 60 create_test_client || fail "Keycloak did not come back"
login() {
  http https://auth.vivara.localhost/realms/vivara/protocol/openid-connect/token \
    -d grant_type=password -d client_id=vivara-e2e --data-urlencode "username=$(jq -r .email "$work/people.json")" \
    --data-urlencode "password@$work/password" | jq -er .access_token >"$work/token"
}
eventually 60 login || fail "the account is gone"
[[ $(cut -d. -f2 "$work/token" | jq -Rr 'gsub("-"; "+") | gsub("_"; "/") | @base64d | fromjson | .tid') == \
  "$(jq -r .tenant "$work/people.json")" ]] || fail "the token names another tenant"
