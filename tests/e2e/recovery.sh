#!/usr/bin/env bash
# All databases are lost and come back as of a moment in time (phase 9 exit gate): what was written before it is
# there to the last row, what was written after it is not, whoever left after it is forgotten again, and the
# app goes on.
# Usage: recovery.sh     needs the web app, tenant, identity, notification, chat and backup
#        recovery.sh compare <file>    internal: whether the databases hold what the file says
set -euo pipefail
# shellcheck source=lib.sh
source "$(dirname "${BASH_SOURCE[0]}")/lib.sh"
here=$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)
databases=(tenant identity notification keycloak)

# Every table and collection with the number of its rows and a sum over their content.
content() {
  local database
  for database in "${databases[@]}"; do
    k -n vivara-postgres exec -i vivara-1 -c postgres -- psql -U postgres -v ON_ERROR_STOP=1 -qAt -d "$database" <<'SQL' | sed "s/^/$database /"
SELECT format('SELECT %L, count(*), md5(coalesce(string_agg(md5(t::text), '''' ORDER BY md5(t::text)), '''')) FROM %I.%I t;',
              tablename, schemaname, tablename)
FROM pg_tables WHERE schemaname NOT IN ('pg_catalog', 'information_schema') ORDER BY 1 \gexec
SQL
  done
  {
    echo 'const admin = connect("mongodb://127.0.0.1:27017/admin?directConnection=true");'
    echo 'admin.auth(process.env.MONGO_INITDB_ROOT_USERNAME, process.env.MONGO_INITDB_ROOT_PASSWORD);'
    cat <<'JS'
const chat = admin.getSiblingDB("chat");
for (const name of chat.getCollectionNames().sort()) {
  const all = chat.getCollection(name).find().sort({ _id: 1 }).toArray();
  const sum = require("crypto").createHash("md5").update(EJSON.stringify(all, { relaxed: false })).digest("hex");
  print(`chat ${name}|${all.length}|${sum}`);
}
JS
  } | k -n vivara-mongodb exec -i mongodb-0 -c mongodb -- \
    sh -c 'cat >/tmp/sum.js && mongosh --quiet --nodb /tmp/sum.js; code=$?; rm -f /tmp/sum.js; exit $code'
}

if [[ ${1:-} == compare ]]; then
  trap 'rm -rf "$work"' EXIT
  content >"$work/now"
  diff "$2" "$work/now" || fail "the databases do not hold what they held at that moment"
  echo "$(wc -l <"$2") tables and collections with $(awk -F'|' '{n += $2} END {print n}' "$2") rows are the same"
  exit 0
fi

LEAVER=${LEAVER:-$work/leaver.json}
export LEAVER RECOVERY_FILE=$work/recovery.json OPERATOR_PASSWORD PERSON_PASSWORD
OPERATOR_PASSWORD=$(password_of operator)
PERSON_PASSWORD=$(head -c 24 /dev/urandom | base64 | tr -d '/+=\n')
browser() { (cd "$here/../../web" && npx playwright test recovery -g "$1" --config playwright.cluster.config.ts --trace off); }

say "people use the app after the last whole copy"
browser 'before:'

# Mails and marks still follow what people did. The moment is one at which nothing changes.
quiet() {
  content >"$work/before"
  sleep 10
  moment=$(date -u +%Y-%m-%dT%H:%M:%SZ)
  sleep 10
  content >"$work/after"
  cmp -s "$work/before" "$work/after"
}
eventually 300 quiet || { diff "$work/before" "$work/after"; fail "the databases never rest"; }
say "the moment to come back to is $moment"

say "later somebody writes, and somebody leaves"
browser 'too late:'
leaver=$(jq -er .email "$LEAVER")
(cd "$here/../../web" &&
  LEAVER_EMAIL=$leaver LEAVER_PASSWORD=$PERSON_PASSWORD LEAVER_FILE="$work/left" SERVICES="identity tenant chat" \
    npx playwright test leaving --config playwright.cluster.config.ts --trace off)
person=$(cat "$work/left")

say "nothing more happens before the log is stored"
end=$(date +%s)
stored() {
  local wal log
  wal=$(k -n vivara-postgres exec vivara-1 -c postgres -- \
    psql -U postgres -qAt -c "SELECT coalesce(extract(epoch FROM last_archived_time)::bigint, 0) FROM pg_stat_archiver")
  log=$(k -n vivara-backup get cronjob mongodb-log -o jsonpath='{.status.lastSuccessfulTime}')
  ((wal > end)) && [[ -n $log ]] && (($(date -u -d "$log" +%s) > end + 30))
}
eventually 720 stored || fail "the log was not stored"
echo "after $(($(date +%s) - end)) seconds; this is what a disaster can cost"

say "all databases are lost, with their volumes"
k -n vivara-postgres delete cluster.postgresql.cnpg.io vivara --cascade=foreground --timeout 180s
k -n vivara-mongodb scale statefulset/mongodb --replicas 0
k -n vivara-mongodb wait pod/mongodb-0 --for=delete --timeout 120s
k -n vivara-mongodb delete pvc --all --timeout 120s
k -n vivara-mongodb scale statefulset/mongodb --replicas 1
[[ -z $(k -n vivara-postgres get pvc -o name) ]] || k -n vivara-postgres wait pvc --all --for=delete --timeout 120s

ARCHIVE=vivara BEFORE_START="$here/recovery.sh compare $work/before" "$here/../../tools/scripts/restore.sh" "$moment"

say "the app goes on"
browser 'after:'
"$here/forgotten.sh" "$person" "$leaver" identity tenant chat notification
