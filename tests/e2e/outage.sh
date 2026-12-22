#!/usr/bin/env bash
# With no copy of the service running, the gateway answers in the service's
# place, and keeps to the error format of the contract.
# Usage: outage.sh <service>     needs the service
set -euo pipefail
service=${1:?service}
# shellcheck source=lib.sh
source "$(dirname "${BASH_SOURCE[0]}")/lib.sh"
ns="vivara-$service"

create_test_client
sign_in
copies=$(k -n "$ns" get rollout "$service" -o jsonpath='{.spec.replicas}')
scale() { k -n "$ns" patch rollout "$service" --type merge -p "{\"spec\":{\"replicas\":$1}}" >/dev/null; }
answer() { api -o "$work/answer.json" -w '%{http_code} %{content_type}' "$app/api/$service/v1/items"; }
answers() { [[ $(answer) == "$1 $2"* ]]; }

say "stop every copy of $service"
scale 0
refused=0
eventually 120 answers 503 application/problem+json || refused=1
last=$(answer) || true
scale "$copies"
((refused == 0)) || fail "the last answer was: $last $(cat "$work/answer.json")"
jq -e '.code == "platform.unavailable"' "$work/answer.json" >/dev/null || fail "unexpected body: $(cat "$work/answer.json")"

say "$service answers again"
eventually 180 answers 200 application/json || fail "$service did not come back"
