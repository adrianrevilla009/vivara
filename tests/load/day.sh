#!/usr/bin/env bash
# Booking and diary under load, with the budgets of the plan (phase 9 exit gate): p95 of reads under 200 ms and
# of writes under 400 ms, errors under 0.5%, and afterwards the read model agrees with the diary.
# Usage: day.sh     needs booking, nutrition, query-service and k6
# RATE: requests per second. PEOPLE and DAYS: how many people with how long a past.
set -euo pipefail
export K6_NO_USAGE_REPORT=true
here=$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)
# shellcheck source=../e2e/lib.sh
source "$here/../e2e/lib.sh"
# shellcheck source=people.sh
source "$here/people.sh"

say "$PEOPLE people with $DAYS days in the diary"
make_people
make_diaries
make_classes

say "an evening in the centre"
(cd "$here" && PEOPLE=$PEOPLE PASSWORD="$work/people-password" CLASSES="$work/classes.json" k6 run --summary-export "$work/k6.json" day.js) ||
  fail "the budgets are missed"

say "the read model agrees with the diary"
begin=$SECONDS
eventually 120 same_days || { diff "$work/diary" "$work/days" | head -20; fail "the days differ"; }
logged=$(jq .metrics.logged.count "$work/k6.json") found=$(new_entries)
[[ ${found%%|*} == "$logged" ]] || fail "$logged entries were confirmed and $found are there"
echo "$logged new entries, $(wc -l <"$work/days") days, equal after $((SECONDS - begin)) seconds"
