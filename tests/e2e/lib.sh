# shellcheck shell=bash disable=SC2034 # the scripts that source it use the variables
# Helpers for the end-to-end scripts; source it. Everything goes through the
# gateway on localhost, as a browser would.
context=k3d-vivara
app=https://app.vivara.localhost
work=$(mktemp -d)
cleanup() {
  jobs -p | xargs -r kill 2>/dev/null || true
  rm -rf "$work"
  # Password logins and the admin session end with the tests.
  k -n vivara-keycloak exec deploy/keycloak -- bash -c '
    [[ -f /tmp/kcadm.config ]] || exit 0
    set -e
    trap "rm -f /tmp/kcadm.config" EXIT
    kc() { /opt/keycloak/bin/kcadm.sh "$@" --config /tmp/kcadm.config; }
    id=$(kc get clients -r vivara -q clientId=vivara-e2e --fields id --format csv --noquotes)
    [[ -z $id ]] || kc delete "clients/$id" -r vivara' >/dev/null 2>&1 ||
    echo "WARNING: the Keycloak client vivara-e2e may still exist; delete it in the admin console" >&2
}
trap cleanup EXIT

k() { kubectl --context "$context" "$@"; }
# The local certificate is self-signed in CI.
http() { curl -sSk --max-time 20 --resolve '*:443:127.0.0.1' "$@"; }
say() { echo "==> $*"; }
fail() { echo "FAILED: $*" >&2; exit 1; }

# eventually <seconds> <command...>
eventually() {
  local end=$((SECONDS + $1))
  shift
  until "$@"; do
    ((SECONDS < end)) || return 1
    sleep 3
  done
}

# A client for scripts, with the claims of the web client; cleanup removes it.
create_test_client() {
  # shellcheck disable=SC2016 # expanded in the pod
  k -n vivara-keycloak exec deploy/keycloak -- bash -c '
    set -e
    kc() { /opt/keycloak/bin/kcadm.sh "$@" --config /tmp/kcadm.config; }
    kc config credentials --server http://localhost:8080 --realm master \
      --user "$KC_BOOTSTRAP_ADMIN_USERNAME" --password "$KC_BOOTSTRAP_ADMIN_PASSWORD" 2>/dev/null
    kc get clients -r vivara -q clientId=vivara-e2e --fields id --format csv | grep -q . && exit 0
    kc get clients -r vivara -q clientId=vivara-web' >"$work/web.json"
  [[ -s $work/web.json ]] || return 0
  jq '{clientId: "vivara-e2e", publicClient: true, enabled: true, standardFlowEnabled: false,
       directAccessGrantsEnabled: true, protocolMappers: [.[0].protocolMappers[] | del(.id)]}' "$work/web.json" |
    k -n vivara-keycloak exec -i deploy/keycloak -- /opt/keycloak/bin/kcadm.sh create clients -r vivara -f - --config /tmp/kcadm.config
}

demo_password() { k -n vivara-keycloak get secret keycloak-demo -o jsonpath='{.data.password}' | base64 -d; }

# Writes an Authorization header to $work/auth. Tokens live five minutes.
sign_in() {
  local token
  token=$(http https://auth.vivara.localhost/realms/vivara/protocol/openid-connect/token \
    -d grant_type=password -d client_id=vivara-e2e -d username=demo --data-urlencode "password@"<(demo_password) |
    jq -er .access_token) || fail "Keycloak gave no token"
  echo "Authorization: Bearer $token" >"$work/auth.new"
  mv "$work/auth.new" "$work/auth"
}

api() { http -H "@$work/auth" "$@"; }
status() { api -o /dev/null -w '%{http_code}' "$@"; }

grafana_login() {
  local password
  password=$(k -n vivara-monitoring get secret grafana -o jsonpath='{.data.admin-password}' | base64 -d)
  echo "user = \"admin:$password\"" >"$work/grafana"
}

# spans <trace id>: writes "<service> <span name>" lines to $work/spans, read from Tempo through Grafana.
spans() {
  http -K "$work/grafana" "https://grafana.vivara.localhost/api/datasources/proxy/uid/tempo/api/traces/$1" |
    jq -r '[.batches[]? | (.resource.attributes[]? | select(.key == "service.name") | .value.stringValue) as $service
      | .scopeSpans[]?.spans[]? | "\($service) \(.name)"] | unique | .[]' >"$work/spans" 2>/dev/null
}
