#!/usr/bin/env bash
# Opens a centre whose administrator is the demo account, the way people do it: an operator creates it, the
# invitation arrives by mail and the demo account accepts it. Once: it does nothing when a centre is there.
# Called by tools/scripts/preview.sh, with VIVARA_PUBLIC_URL, when everything runs.
set -euo pipefail

public=${VIVARA_PUBLIC_URL:?}
email=demo@vivara.localhost
mails=https://mail.vivara.localhost/api/v1
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT

fail() { echo "demo centre: $*" >&2; exit 1; }
http() { curl -sSk --max-time 30 --resolve '*:443:127.0.0.1' "$@"; }
password_of() {
  kubectl --context k3d-vivara -n vivara-keycloak get secret "keycloak-$1" -o jsonpath='{.data.password}' | base64 -d
}

# sign_in <realm> <client> <redirect path> <user> [name to type]: through the login page, like a browser (code flow with
# PKCE). Writes the Authorization header to $work/<user>.
sign_in() {
  local realm="https://auth.vivara.localhost/realms/$1/protocol/openid-connect" verifier challenge action code token
  verifier=$(openssl rand -hex 32)
  challenge=$(printf %s "$verifier" | openssl dgst -sha256 -binary | base64 | tr '+/' '-_' | tr -d '=')
  # The form leads to the public address; here it is reached without the way around.
  action=$(http --cookie-jar "$work/$4.cookies" --get "$realm/auth" -d response_type=code -d scope=openid \
    -d "client_id=$2" --data-urlencode "redirect_uri=$public$3" -d "code_challenge=$challenge" \
    -d code_challenge_method=S256 | sed -n 's/.*action="\([^"]*\)".*/\1/p' | head -n 1 |
    sed "s/&amp;/\&/g; s#^$public#https://auth.vivara.localhost#")
  [[ $action == https://auth.vivara.localhost/* ]] || fail "no login page for $4"
  code=$(http --cookie "$work/$4.cookies" -o /dev/null -w '%{redirect_url}' "$action" \
    --data-urlencode "username=${5:-$4}" --data-urlencode "password@"<(password_of "$4") | sed -n 's/.*[?&]code=\([^&]*\).*/\1/p')
  [[ -n $code ]] || fail "$4 could not sign in"
  token=$(http "$realm/token" -d grant_type=authorization_code -d "client_id=$2" -d "code=$code" \
    --data-urlencode "redirect_uri=$public$3" -d "code_verifier=$verifier" | jq -er .access_token) ||
    fail "$4 got no token"
  echo "Authorization: Bearer $token" >"$work/$4"
}

# api <user> <path> [curl arguments]
api() {
  local user=$1 path=$2
  shift 2
  http --fail-with-body -H "@$work/$user" -H 'Content-Type: application/json' "https://app.vivara.localhost/api$path" "$@"
}

new_key() { echo "Idempotency-Key: $(cat /proc/sys/kernel/random/uuid)"; }

# newest_mail: id of the last mail to the demo account, if there is one.
newest_mail() { http --get "$mails/search" --data-urlencode "query=to:\"$email\"" | jq -r '.messages[0].ID // empty'; }

# By address: Keycloak makes it the user name as soon as a service changes the account.
sign_in vivara vivara-web / demo "$email"
[[ $(api demo /tenant/v1/me/tenants | jq '.items // . | length') == 0 ]] || exit 0

sign_in vivara-root vivara-root-web /root/ operator
centre=$(api operator /tenant/v1/root/tenants | jq -r '.items[-1].id // empty')
if [[ -z $centre ]]; then
  api operator /tenant/v1/root/tenants -H "$(new_key)" -d "{
    \"name\": \"Vivara Demo\", \"type\": \"GYM\", \"plan\": \"UNLIMITED\",
    \"timeZone\": \"Europe/Madrid\", \"locale\": \"es\", \"adminEmail\": \"$email\"}" >/dev/null
elif [[ -z $(newest_mail) ]]; then
  # Mails do not survive a pause: one between the invitation and its answer loses it.
  api operator "/tenant/v1/root/tenants/$centre/admin-invitations" -H "$(new_key)" -d "{\"email\": \"$email\"}" >/dev/null
fi

invitation=""
for _ in {1..30}; do
  id=$(newest_mail)
  [[ -z $id ]] || invitation=$(http "$mails/message/$id" | jq -r .Text | sed -n 's/.*\/join#\([A-Za-z0-9._-]*\).*/\1/p' | head -n 1)
  [[ -z $invitation ]] || break
  sleep 2
done
[[ -n $invitation ]] || fail "the invitation did not arrive"
tenant=$(api demo /tenant/v1/invitations/accept -d "{\"token\": \"$invitation\"}" | jq -er .tenantId)
api demo /tenant/v1/me/active-tenant -X PUT -d "{\"tenantId\": \"$tenant\"}" >/dev/null
echo "demo centre: ready"
