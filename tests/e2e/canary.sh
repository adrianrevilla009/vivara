#!/usr/bin/env bash
# Releases a good version, which the analysis must promote, and a broken one,
# which it must abort while users keep getting answers (phase 1 exit gate).
# Usage: canary.sh <service>     needs the service and the observability group
set -euo pipefail
service=${1:?service}
# shellcheck source=lib.sh
source "$(dirname "${BASH_SOURCE[0]}")/lib.sh"
ns="vivara-$service"
items="$app/api/$service/v1/items"

create_test_client
sign_in
rollout() { k -n "$ns" get rollout "$service" -o jsonpath="{$1}"; }
phase_is() { [[ $(rollout .status.phase) == "$1" ]]; }
stable_weight() { k -n "$ns" get httproute "$service" -o jsonpath='{.spec.rules[0].backendRefs[0].weight}'; }

# Steady traffic for the analysis to judge.
traffic() {
  local signed=$SECONDS
  while true; do
    if ((SECONDS - signed > 120)); then
      sign_in
      signed=$SECONDS
    fi
    status "$items" >>"$work/statuses" || true
    echo >>"$work/statuses"
    sleep 0.1
  done
}
traffic &

# release <env name> <value>: a new version that differs in one variable
release() {
  k -n "$ns" get rollout "$service" -o json |
    jq --arg name "$1" --arg value "$2" '
      .spec.template.spec.containers[0].env |= (map(select(.name != $name)) + [{name: $name, value: $value}])
      | del(.status)' | k apply --server-side --force-conflicts --field-manager=e2e -f - >/dev/null
}
released() { phase_is Healthy && [[ $(rollout .status.stableRS) == $(rollout .status.currentPodHash) && $(rollout .status.stableRS) != "$1" ]]; }
progress() { k -n "$ns" get rollout,analysisrun,pods -o wide; k -n "$ns" get analysisrun -o json | jq -c '.items[].status.metricResults[]? | {name, phase, m: [.measurements[]?.value]}'; }

say "a good version is promoted by its analysis"
before=$(rollout .status.stableRS)
release RELEASE good
eventually 60 phase_is Progressing || eventually 1 phase_is Paused || fail "the release never started"
eventually 600 released "$before" || { progress; fail "the good version was not promoted"; }
runs=$(k -n "$ns" get analysisrun -o json | jq '[.items[] | select(.status.phase == "Successful")] | length')
((runs >= 2)) || { progress; fail "expected two successful analyses, saw $runs"; }
progress

# errors: share of answers that were not 200, in percent
errors() { grep . "$work/statuses" | awk '$1 != 200 { bad++ } END { printf "%d", 100 * bad / NR }'; }
(($(errors) < 2)) || { sort "$work/statuses" | uniq -c; fail "users saw errors during the good release"; }

say "a version that cannot check tokens is aborted"
good=$(rollout .status.stableRS)
: >"$work/statuses"
release OIDC_JWKS_URI http://127.0.0.1:1/unreachable
eventually 600 phase_is Degraded || { progress; fail "the broken version was not aborted"; }
progress
k -n "$ns" get analysisrun -o json | jq -e 'any(.items[]; .status.phase == "Failed")' >/dev/null ||
  fail "the release failed, but not because of its analysis"
[[ $(rollout .status.stableRS) == "$good" ]] || fail "the stable version changed"
all_stable() { [[ $(stable_weight) == 100 ]]; }
eventually 60 all_stable || fail "traffic still reaches the broken version"
for _ in $(seq 20); do
  [[ $(status "$items") == 200 ]] || fail "users see errors after the abort"
done

say "statuses users saw during the bad release (a quarter goes to the canary):"
sort "$work/statuses" | grep . | uniq -c
(($(errors) < 35)) || fail "the broken version reached too many users"
