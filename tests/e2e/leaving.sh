#!/usr/bin/env bash
# Somebody whom another test left behind takes their data along and deletes their account; then no store
# names them any more, except for what the law or the safety of the centres wants (phase 9 exit gate).
# Usage: leaving.sh <person file> <service...>
#   person file: JSON with the email and the password that the test before wrote; it is deleted
#   service:     who has to hold something about the person, and is looked through afterwards
set -euo pipefail
# shellcheck source=lib.sh
source "$(dirname "${BASH_SOURCE[0]}")/lib.sh"

file=$(realpath "$1") services=("${@:2}")
trap 'rm -f "$file"; cleanup' EXIT
email=$(jq -er .email "$file")

say "a download and a goodbye, in a browser"
(cd "$(dirname "${BASH_SOURCE[0]}")/../../web" &&
  LEAVER_EMAIL=$email LEAVER_PASSWORD=$(jq -er .password "$file") LEAVER_FILE="$work/leaver" SERVICES="${services[*]}" \
    npx playwright test leaving --config playwright.cluster.config.ts --trace off)
person=$(cat "$work/leaver")
[[ $person =~ ^[0-9a-f-]{36}$ ]] || fail "the browser named nobody"

"$(dirname "${BASH_SOURCE[0]}")/forgotten.sh" "$person" "$email" "${services[@]}"
