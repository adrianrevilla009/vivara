#!/usr/bin/env bash
# While people book and log food, one part after the other crashes: services, the connector, Kafka and PostgreSQL.
# Afterwards everything that was confirmed is there once, and so is every event that followed (phase 9 exit gate).
# Usage: crashes.sh     needs booking, notification, nutrition, query-service and k6
set -euo pipefail
export K6_NO_USAGE_REPORT=true
here=$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)
# shellcheck source=../e2e/lib.sh
source "$here/../e2e/lib.sh"
export PEOPLE=${PEOPLE:-15} DAYS=${DAYS:-10} LASTS=${LASTS:-15m}
# shellcheck source=people.sh
source "$here/people.sh"
kafka() { k -n vivara-kafka exec -i vivara-combined-0 -c kafka -- "bin/$1.sh" --bootstrap-server localhost:9092 "${@:2}"; }

say "$PEOPLE people"
make_people
make_diaries
make_classes

(cd "$here" && PASSWORD="$work/people-password" CLASSES="$work/classes.json" SAID="$work/said.json" k6 run --quiet steady.js) &
people=$!
sleep 20

# crash <namespace> <label>: ends its pods without a warning, and waits until others do the work
crash() {
  local ns=$1 label=$2 old begin=$SECONDS
  old=$(k -n "$ns" get pods -l "$label" -o jsonpath='{.items[*].metadata.uid}')
  [[ -n $old ]] || fail "$ns has no pod with $label"
  k -n "$ns" delete pods -l "$label" --grace-period=0 --force >/dev/null 2>&1
  back() {
    k -n "$ns" get pods -l "$label" -o json | jq -e --arg old "$old" '
      [.items[] | select(.metadata.uid as $uid | $old | contains($uid) | not)
        | select(any(.status.conditions[]?; .type == "Ready" and .status == "True"))] | length > 0' >/dev/null
  }
  eventually 240 back || fail "$ns does not come back"
  echo "$ns: ready again after $((SECONDS - begin)) seconds"
  sleep 15
}

say "one crash after the other"
for name in nutrition query-service booking notification; do
  crash "vivara-$name" "app.kubernetes.io/name=$name"
done
crash vivara-connect app.kubernetes.io/name=debezium-connect
crash vivara-kafka strimzi.io/name=vivara-kafka
crash vivara-postgres cnpg.io/instanceName=vivara-1
kill -0 "$people" 2>/dev/null || fail "the people stopped before the last crash"

say "the people finish"
wait "$people" || fail "somebody was not served: $(cat "$work/said.json")"

say "what was confirmed is there, once"
begin=$SECONDS
said=$(jq -r '"\(.entries)|\(.energy)"' "$work/said.json") found=$(new_entries)
[[ $found == "$said" ]] || fail "confirmed were $said entries with their energy, and there are $found"
sql booking <<<"SELECT id FROM booking WHERE tenant_id = '$tenant' ORDER BY id" >"$work/bookings"
[[ $(wc -l <"$work/bookings") == "$(jq .bookings "$work/said.json")" ]] ||
  fail "confirmed were $(jq .bookings "$work/said.json") bookings, and there are $(wc -l <"$work/bookings")"

say "every event arrived, and none counted twice"
eventually 300 same_days || { diff "$work/diary" "$work/days" | head -20; fail "the days differ"; }
confirmations() {
  sql notification <<<"SELECT booking_id FROM message WHERE tenant_id = '$tenant' AND kind = 'CONFIRMED' AND channel = 'EMAIL' ORDER BY booking_id" >"$work/messages"
  cmp -s "$work/bookings" "$work/messages"
}
eventually 300 confirmations || { diff "$work/bookings" "$work/messages" | head -20; fail "not one message for each booking"; }
echo "the last one $((SECONDS - begin)) seconds after the people stopped"
sleep 20 # what comes twice comes late
{ same_days && confirmations; } || fail "something counted twice"
dead=$(for topic in $(kafka kafka-topics --list </dev/null | grep -e '-dlt$' || true); do
  kafka kafka-get-offsets --topic "$topic" </dev/null
done | awk -F: '$3 > 0')
[[ -z $dead ]] || fail "dead letters: $dead"
jq -c . "$work/said.json"
