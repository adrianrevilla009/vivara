#!/usr/bin/env bash
# Somebody whom another test left behind takes their data along and deletes their account; then no store
# names them any more, except for what the law or the safety of the centres wants (phase 9 exit gate).
# Usage: leaving.sh <person file> <service...>
#   person file: JSON with the email and the password that the test before wrote; it is deleted
#   service:     who has to hold something about the person, and is looked through afterwards
set -euo pipefail
# shellcheck source=lib.sh
source "$(dirname "${BASH_SOURCE[0]}")/lib.sh"

file=$(realpath "$1") services=("${@:2}")
trap 'rm -f "$file"; cleanup' EXIT
email=$(jq -er .email "$file")

say "a download and a goodbye, in a browser"
(cd "$(dirname "${BASH_SOURCE[0]}")/../../web" &&
  LEAVER_EMAIL=$email LEAVER_PASSWORD=$(jq -er .password "$file") LEAVER_FILE="$work/leaver" SERVICES="${services[*]}" \
    npx playwright test leaving --config playwright.cluster.config.ts --trace off)
person=$(cat "$work/leaver")
[[ $person =~ ^[0-9a-f-]{36}$ ]] || fail "the browser named nobody"

# Bookings, invoices and the audit log keep the id, which nothing connects with a name any more.
kept() {
  case $1 in
    audit) echo audit_entry ;;
    billing) printf '%s\n' booking_payment credit_entry credit_lot invoice membership purchase ;;
    identity) echo erasure ;;
  esac
}
# tables <database> <text>: the tables that hold the text anywhere
tables() {
  k -n vivara-postgres exec vivara-1 -c postgres -- pg_dump -U postgres --data-only --inserts -d "$1" >"$work/dump" || return 1
  { grep -Fi -- "$2" "$work/dump" || true; } | sed -nE 's/^INSERT INTO public\.("?)([a-z_]+)\1 .*/\2/p' | sort -u
}
# documents <database> <uuid> <text>: the collections that hold one of them
documents() {
  {
    echo 'const admin = connect("mongodb://127.0.0.1:27017/admin?directConnection=true");'
    echo 'admin.auth(process.env.MONGO_INITDB_ROOT_USERNAME, process.env.MONGO_INITDB_ROOT_PASSWORD);'
    printf 'const [name, id, text] = ["%s", "%s", "%s"];\n' "$1" "$2" "$3"
    cat <<'JS'
const binary = Buffer.from(id.replaceAll("-", ""), "hex").toString("base64");
const store = admin.getSiblingDB(name);
for (const collection of store.getCollectionNames()) {
  const found = store.getCollection(collection).find().toArray().some((one) => {
    const written = EJSON.stringify(one, { relaxed: false });
    return [binary, id, text].some((needle) => written.includes(needle));
  });
  if (found) print(collection);
}
JS
  } | k -n vivara-mongodb exec -i mongodb-0 -c mongodb -- \
    sh -c 'cat >/tmp/look.js && mongosh --quiet --nodb /tmp/look.js; code=$?; rm -f /tmp/look.js; exit $code'
}
# names <service>: where the person is still written and should not be
names() {
  if [[ $1 == chat ]]; then
    documents "$1" "$person" "$email"
  else
    tables "$1" "$person" >"$work/tables" || return 1
    comm -23 "$work/tables" <(kept "$1" | sort)
    tables "$1" "$email"
  fi
}

# What one service told another during the first round goes with the second, an hour later. Not everybody waits so long.
hour_passes() {
  echo "an hour passes"
  k -n vivara-postgres exec vivara-1 -c postgres -- psql -qU postgres -d identity \
    -c "UPDATE erasure SET asked_at = asked_at - interval '1 hour' WHERE person_id = '$person'"
}

say "no store names them any more"
for service in keycloak "${services[@]}"; do
  forgotten() {
    names "$service" >"$work/names" || fail "$service cannot be read"
    [[ ! -s $work/names ]]
  }
  eventually 60 forgotten || { hour_passes && eventually 240 forgotten; } ||
    fail "$service still names the person in: $(tr '\n' ' ' <"$work/names")"
  echo "$service: nothing"
done
