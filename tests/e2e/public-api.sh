#!/usr/bin/env bash
# A program of a centre plans classes with a key, hears of new people through a webhook that fails once,
# and is stopped when it asks too much (phase 9, steps 9.2 and 9.3).
# Usage: public-api.sh     needs the web app, tenant, identity, booking, integration and webhook-fake
set -euo pipefail
# shellcheck source=lib.sh
source "$(dirname "${BASH_SOURCE[0]}")/lib.sh"

say "a key and a webhook, made in a browser"
head -c 24 /dev/urandom | base64 | tr -d '/+=\n' >"$work/password"
(cd "$(dirname "${BASH_SOURCE[0]}")/../../web" &&
  OPERATOR_PASSWORD=$(password_of operator) PERSON_PASSWORD=$(cat "$work/password") \
    npx playwright test public-api --config playwright.cluster.config.ts --trace off)

say "nobody reads or writes without a token"
for path in api-keys webhooks; do
  answer=$(http -o /dev/null -w '%{http_code}' "$app/api/integration/v1/$path")
  [[ $answer == 401 ]] || fail "$path answered $answer without a token"
done

say "everybody can read what the API offers"
http "$app/openapi.json" | jq -e '.paths["/api/booking/v1/classes"].post and .webhooks' >/dev/null ||
  fail "the description of the API is not there"
