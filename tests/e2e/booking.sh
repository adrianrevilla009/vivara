#!/usr/bin/env bash
# A full class, its waitlist and the messages about it; a message that nobody
# can read ends in the dead-letter topic; a reminder arrives although the mail
# server was away when it was due (phase 4 exit gate).
# Usage: booking.sh     needs the web app, tenant, identity, booking and notification
set -euo pipefail
# shellcheck source=lib.sh
source "$(dirname "${BASH_SOURCE[0]}")/lib.sh"

topic=vivara.booking.booking.v1
kafka() { k -n vivara-kafka exec -i vivara-combined-0 -c kafka -- "bin/$1.sh" --bootstrap-server localhost:9092 "${@:2}"; }
sql() { k -n vivara-postgres exec -i vivara-1 -c postgres -- psql -U postgres -d notification -v ON_ERROR_STOP=1 -At; }

say "an event that nobody can read goes to the dead letters, and the exporter shows it"
dead_letters() { kafka kafka-get-offsets --topic "$topic-dlt" 2>/dev/null | awk -F: '{n += $3} END {print n + 0}'; }
before=$(dead_letters || echo 0)
echo 'not an event' | kafka kafka-console-producer --topic "$topic"
dead() { (($(dead_letters) > before)); }
eventually 120 dead || fail "no dead letter"
# metric <namespace> <label> <port> <text>: whether the pods that Prometheus reads show it.
metric() {
  local pod
  pod=$(k -n "$1" get pods -l "$2" -o jsonpath='{.items[0].metadata.name}') || return 1
  k get --raw "/api/v1/namespaces/$1/pods/$pod:$3/proxy/metrics" >"$work/metrics" 2>/dev/null || return 1
  grep -q "$4" "$work/metrics"
}
eventually 90 metric vivara-kafka strimzi.io/name=vivara-kafka-exporter 9404 \
  "^kafka_topic_partition_current_offset{.*topic=\"$topic-dlt\"} [1-9]" || fail "the alert for dead letters would stay silent"
eventually 90 metric vivara-postgres cnpg.io/cluster=vivara 9187 \
  '^cnpg_pg_replication_slots_active{.*slot_name="booking_outbox".*} 1' || fail "the alert for unread events would stay silent"

say "one seat, two people, in browsers"
head -c 24 /dev/urandom | base64 | tr -d '/+=\n' >"$work/password"
(cd "$(dirname "${BASH_SOURCE[0]}")/../../web" &&
  OPERATOR_PASSWORD=$(password_of operator) PERSON_PASSWORD=$(cat "$work/password") \
    BOOKING_FILE="$work/booking.json" \
    npx playwright test booking --config playwright.cluster.config.ts --trace off)

say "the mail server is away when the reminder is due"
mail_server() { k -n vivara-mailpit scale deployment/mailpit --replicas="$1"; }
trap 'mail_server 1 || true; cleanup' EXIT
class=$(jq -r .class "$work/booking.json")
[[ $class =~ ^Yoga\ [0-9a-f]{8}$ ]] || fail "no class from the browser"
mail_server 0
reminder() { [[ $(sql <<<"SELECT $1 FROM message WHERE kind = 'REMINDER' AND channel = 'EMAIL' AND state <> 'CANCELLED' AND class_name = '$class'") == "$2" ]]; }
reminder "state" "PENDING" || fail "the reminder does not wait: the browser part took too long"
eventually 900 reminder "state, attempts > 0, reason IS NOT NULL" "PENDING|t|t" || {
  sql <<<"SELECT kind, channel, state, due_at, next_at, attempts, reason FROM message"
  fail "no failed attempt"
}
mail_server 1
k -n vivara-mailpit rollout status deployment/mailpit --timeout=120s

say "it arrives with a later attempt, once"
eventually 900 reminder "state" "SENT" || fail "the reminder was not sent"
query=$(jq -r '"to:\"\(.email)\" subject:\"\(.subject)\"" | @uri' "$work/booking.json")
arrived() { [[ $(http "https://mail.vivara.localhost/api/v1/search?query=$query" | jq .messages_count) == 1 ]]; }
eventually 60 arrived || fail "the reminder is not in the mailbox"
sleep 20 # a second one would leave with the next rounds of the sender
arrived || fail "the reminder came more than once"

say "without a token nobody sees classes or messages"
for path in "booking/v1/bookings" "notification/v1/me/preferences" "notification/v1/root/failed-messages"; do
  answer=$(http -o /dev/null -w '%{http_code}' "$app/api/$path")
  [[ $answer == 401 ]] || fail "$path answered $answer without a token"
done
