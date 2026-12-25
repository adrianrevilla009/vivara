#!/usr/bin/env bash
# A person agrees to health data, adds a food, finds it, logs it and sees the
# day in the trends (phase 3 exit gate).
# Usage: nutrition.sh     needs the web app and the services up to query-service and photo-analysis
set -euo pipefail
# shellcheck source=lib.sh
source "$(dirname "${BASH_SOURCE[0]}")/lib.sh"

say "a day in the diary, in a browser"
head -c 24 /dev/urandom | base64 | tr -d '/+=\n' >"$work/password"
(cd "$(dirname "${BASH_SOURCE[0]}")/../../web" &&
  OPERATOR_PASSWORD=$(password_of operator) PERSON_PASSWORD=$(cat "$work/password") \
    npx playwright test nutrition --config playwright.cluster.config.ts --trace off)

say "without a token nobody reads a diary or asks about a photo"
for path in nutrition/v1/diary/2026-12-01 photo-analysis/v1/allowance "query-service/v1/nutrition/days?from=2026-12-01&to=2026-12-02"; do
  answer=$(http -o /dev/null -w '%{http_code}' "$app/api/$path")
  [[ $answer == 401 ]] || fail "$path answered $answer without a token"
done
