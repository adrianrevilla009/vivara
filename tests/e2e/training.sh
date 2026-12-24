#!/usr/bin/env bash
# People log workouts, follow programs, compare results and take in files (phase 8 exit gate).
# Usage: training.sh     needs the web app, tenant, identity and training
set -euo pipefail
# shellcheck source=lib.sh
source "$(dirname "${BASH_SOURCE[0]}")/lib.sh"

say "two people train in one centre"
head -c 24 /dev/urandom | base64 | tr -d '/+=\n' >"$work/password"
(cd "$(dirname "${BASH_SOURCE[0]}")/../../web" &&
  OPERATOR_PASSWORD=$(password_of operator) PERSON_PASSWORD=$(cat "$work/password") \
    npx playwright test training --config playwright.cluster.config.ts --trace off)

say "nobody reads or writes without a token"
for path in exercises records me/programs benchmarks; do
  answer=$(http -o /dev/null -w '%{http_code}' "$app/api/training/v1/$path")
  [[ $answer == 401 ]] || fail "$path answered $answer without a token"
done
