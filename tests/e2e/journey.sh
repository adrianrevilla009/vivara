#!/usr/bin/env bash
# An item travels from the API through the outbox and Kafka to the read model,
# and Grafana shows the whole way as one trace (phase 1 exit gate).
# Usage: journey.sh <service>     needs the service and the observability group
set -euo pipefail
service=${1:?service}
# shellcheck source=lib.sh
source "$(dirname "${BASH_SOURCE[0]}")/lib.sh"
items="$app/api/$service/v1/items"

create_test_client
sign_in

say "the gateway refuses a request without a token"
refusal=$(http -o /dev/null -w '%{http_code} %{content_type}' "$items")
[[ $refusal == "401 application/problem+json" ]] || fail "without a token the answer was: $refusal"

say "register an item"
trace=$(head -c 16 /dev/urandom | od -An -tx1 | tr -d ' \n')
name="Journey $trace"
register() {
  api --fail-with-body "$items" -H 'Content-Type: application/json' -H "Idempotency-Key: $trace" \
    -H "traceparent: 00-$trace-00f067aa0ba902b7-01" -d "{\"name\":\"$name\"}"
}
eventually 60 register >"$work/registered.json" || fail "registering failed: $(cat "$work/registered.json")"
id=$(tail -n 1 "$work/registered.json" | jq -er .id)
[[ $(register | jq -r .id) == "$id" ]] || fail "a retry created another item"

say "the item reaches the read model"
listed() { api "$items" | jq -e --arg id "$id" 'any(.items[]; .id == $id)' >/dev/null; }
eventually 60 listed || fail "item $id never appeared in the list"

say "Grafana shows one trace from the request to the read model"
grafana_login
complete() {
  spans "$trace" && grep -qx "$service POST /v1/items" "$work/spans" && grep -q "INSERT $service.outbox" "$work/spans" &&
    grep -q "^$service vivara.$service.item.v1 process" "$work/spans" && grep -q "INSERT $service.item_view" "$work/spans"
}
eventually 90 complete || fail "trace $trace is incomplete: $(cat "$work/spans")"
say "trace $trace:"
cat "$work/spans"
