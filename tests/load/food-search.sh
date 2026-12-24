#!/usr/bin/env bash
# An operator loads the foods of the open databases; then k6 searches them under
# load (phase 3 exit gate).
# Usage: food-search.sh     needs food-catalog, data-loader and k6
# LEAST: how many foods there must be. SOURCES: what to load. RATE: requests per second.
set -euo pipefail
export K6_NO_USAGE_REPORT=true
here=$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)
# shellcheck source=../e2e/lib.sh
source "$here/../e2e/lib.sh"
LEAST=${LEAST:-300000} SOURCES=${SOURCES:-USDA OPEN_FOOD_FACTS}
loads="$app/api/data-loader/v1/root/loads"

sql() { k -n vivara-postgres exec -i vivara-1 -c postgres -- psql -U postgres -d food-catalog -v ON_ERROR_STOP=1 -At; }

# What else the machine and the database do meanwhile, to tell a slow search from a busy machine.
busy() {
  while sleep 30; do
    echo "machine: load $(cut -d' ' -f1-3 /proc/loadavg), $(vmstat 5 2 | awk 'END { print "user " $13 "% system " $14 "% idle " $15 "% disk " $16 "% stolen " $17 "%" }')"
    echo "SELECT 'database: ' || left(regexp_replace(query, '\s+', ' ', 'g'), 80) FROM pg_stat_activity
      WHERE backend_type = 'autovacuum worker' OR (state = 'active' AND pid <> pg_backend_pid()
        AND now() - query_start > interval '1 second' AND backend_type = 'client backend')" | sql || true
  done
}

create_test_client vivara-root vivara-root-web
create_test_client

start() {
  (sign_in vivara-root operator) || return 1
  api --fail-with-body "$loads" -H "Idempotency-Key: load-$1-$$-$RANDOM" --json "{\"source\":\"$1\"}"
}
state_of() {
  (sign_in vivara-root operator) || return 1
  api --fail-with-body "$loads" | jq -c --arg source "$1" '[.items[] | select(.source == $source)][0]' >"$work/load.json"
}
finished() {
  state_of "$1" || return 1
  jq -c '{source, state, read, rejected, sent, failure}' "$work/load.json"
  [[ $(jq -r .state "$work/load.json") != RUNNING ]]
}

for source in $SOURCES; do
  say "load $source"
  eventually 60 start "$source" || fail "the load of $source did not start"
  SECONDS=0
  until finished "$source"; do
    ((SECONDS < 3600)) || fail "the load of $source takes too long"
    sleep 30
  done
  [[ $(jq -r .state "$work/load.json") == COMPLETED ]] || fail "the load of $source ended badly"
  echo "$source took $SECONDS s"
  jq .sent "$work/load.json" >>"$work/sent"
done
sent=$(jq -s add "$work/sent")

say "the catalog takes over $sent foods"
found=0
count() { echo 'SELECT count(*) FROM global_food' | sql; }
# The catalog checks every food again and may leave some out, so nearly all is all.
arrived() { found=$(count) && echo "$found foods" && ((found * 1000 >= sent * 999)); }
eventually 1200 arrived || fail "only $(count) of $sent foods arrived"
((found >= LEAST)) || fail "$found foods are fewer than $LEAST"
echo 'SELECT source, count(*), count(barcode) FROM global_food GROUP BY source' | sql

say "search under load"
echo "SELECT jsonb_build_object(
  'names', (SELECT jsonb_agg(array_to_string((regexp_split_to_array(name, '[^[:alnum:]]+'))[1:2], ' '))
            FROM (SELECT name FROM global_food TABLESAMPLE SYSTEM (1)
                  WHERE name ~ '^[[:alpha:]]{4,} [[:alpha:]]{3,}' LIMIT 500) AS picked),
  'barcodes', (SELECT jsonb_agg(barcode) FROM (SELECT barcode FROM global_food TABLESAMPLE SYSTEM (1)
            WHERE barcode IS NOT NULL LIMIT 500) AS picked))" | sql >"$work/sample.json"
jq -e '(.names | length) > 100 and (.barcodes | length) > 100' "$work/sample.json" >/dev/null ||
  fail "the sample of foods is too small"
sign_in
without_person_limit food-catalog
busy &
watching=$!
code=0
SAMPLE="$work/sample.json" AUTH="$work/auth" k6 run "$here/food-search.js" || code=$?
kill "$watching"
((code == 0)) || fail "the search under load missed its limits"
