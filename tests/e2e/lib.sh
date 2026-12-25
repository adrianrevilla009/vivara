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
    for realm in vivara vivara-root; do
      id=$(kc get clients -r "$realm" -q clientId=vivara-e2e --fields id --format csv --noquotes)
      [[ -z $id ]] || kc delete "clients/$id" -r "$realm"
    done' >/dev/null 2>&1 ||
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
  # The command sees the variables of its caller, and must not take this one for its own.
  local _give_up=$((SECONDS + $1))
  shift
  until "$@"; do
    ((SECONDS < _give_up)) || return 1
    sleep 3
  done
}

# create_test_client [realm] [client to copy]: a client for scripts, with the
# claims of the web client; cleanup removes it.
create_test_client() {
  local realm=${1:-vivara} from=${2:-vivara-web}
  # shellcheck disable=SC2016 # expanded in the pod
  k -n vivara-keycloak exec deploy/keycloak -- bash -c '
    set -e
    kc() { /opt/keycloak/bin/kcadm.sh "$@" --config /tmp/kcadm.config; }
    kc config credentials --server http://localhost:8080 --realm master \
      --user "$KC_BOOTSTRAP_ADMIN_USERNAME" --password "$KC_BOOTSTRAP_ADMIN_PASSWORD" 2>/dev/null
    kc get clients -r "$1" -q clientId=vivara-e2e --fields id --format csv | grep -q . && exit 0
    kc get clients -r "$1" -q "clientId=$2"' _ "$realm" "$from" >"$work/web.json"
  [[ -s $work/web.json ]] || return 0
  jq '{clientId: "vivara-e2e", publicClient: true, enabled: true, standardFlowEnabled: false,
       directAccessGrantsEnabled: true, protocolMappers: [.[0].protocolMappers[] | del(.id)]}' "$work/web.json" |
    k -n vivara-keycloak exec -i deploy/keycloak -- /opt/keycloak/bin/kcadm.sh create clients -r "$realm" -f - --config /tmp/kcadm.config
}

password_of() { k -n vivara-keycloak get secret "keycloak-$1" -o jsonpath='{.data.password}' | base64 -d; }
demo_password() { password_of demo; }

# sign_in [realm] [user]: writes an Authorization header to $work/auth. Tokens live five minutes.
sign_in() {
  local token realm=${1:-vivara} user=${2:-demo}
  token=$(http "https://auth.vivara.localhost/realms/$realm/protocol/openid-connect/token" \
    -d grant_type=password -d client_id=vivara-e2e -d "username=$user" --data-urlencode "password@"<(password_of "$user") |
    jq -er .access_token) || fail "Keycloak gave no token"
  echo "Authorization: Bearer $token" >"$work/auth.new"
  mv "$work/auth.new" "$work/auth"
}

api() { http -H "@$work/auth" "$@"; }
status() { api -o /dev/null -w '%{http_code}' "$@"; }

# One token stands in for many people here; the gateway would stop a single person.
without_person_limit() {
  k -n "vivara-$1" patch backendtrafficpolicy "$1" --type json -p '[{"op": "remove", "path": "/spec/rateLimit"}]'
  sleep 5
}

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
