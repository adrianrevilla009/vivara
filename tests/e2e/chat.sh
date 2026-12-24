#!/usr/bin/env bash
# Two people write to each other; connections and pods come and go, and every message arrives
# once (phase 7 exit gate).
# Usage: chat.sh     needs the web app, tenant, identity, notification, mongodb and chat
set -euo pipefail
# shellcheck source=lib.sh
source "$(dirname "${BASH_SOURCE[0]}")/lib.sh"

say "two browsers in one conversation"
head -c 24 /dev/urandom | base64 | tr -d '/+=\n' >"$work/password"
(cd "$(dirname "${BASH_SOURCE[0]}")/../../web" &&
  OPERATOR_PASSWORD=$(password_of operator) PERSON_PASSWORD=$(cat "$work/password") \
    npx playwright test chat --config playwright.cluster.config.ts --trace off)

say "nobody reads or listens without a token"
for path in conversations stream reports; do
  answer=$(http -o /dev/null -w '%{http_code}' "$app/api/chat/v1/$path")
  [[ $answer == 401 ]] || fail "$path answered $answer without a token"
done
