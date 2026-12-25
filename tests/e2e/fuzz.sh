#!/usr/bin/env bash
# Sends generated requests, valid and broken, to every operation of a service's
# OpenAPI document and checks that the answers keep to it (Schemathesis).
# Left out: `unsupported_method`. The gateway answers methods it does not know with
# 400, and the service's own test compares its operations with the document.
# Usage: fuzz.sh <service>     needs the service, and schemathesis on the PATH
set -euo pipefail
service=${1:?service}
# shellcheck source=lib.sh
source "$(dirname "${BASH_SOURCE[0]}")/lib.sh"

create_test_client
sign_in
# A refused token would make every answer a well-formed 401, and the run prove nothing.
accepted() { [[ $(status "$app/api/$service/v1/items") == 200 ]]; }
eventually 60 accepted || fail "the API refuses the token"
without_person_limit "$service"
say "a request that is too long gets a problem, not a page of the server"
refused() { # status, length of the query
  local answer
  answer=$(api -o /dev/null -w '%{http_code} %{content_type}' "$app/api/$service/v1/items?cursor=$(printf '%*s' "$2" '' | tr ' ' x)")
  [[ $answer == "$1 application/problem+json" ]] || fail "a query of $2 characters answers $answer"
}
# The server reads 8 KB: here the headers no longer fit, there the address alone.
refused 400 8000
refused 414 20000
say "fuzz $service"
# Tokens live five minutes, so the run stops well before that. The gateway
# certificate is self-signed in CI. It writes only to the demo tenant.
SCHEMATHESIS_HOOKS="$(dirname "${BASH_SOURCE[0]}")/fuzz_hooks.py" \
  schemathesis --config-file "$(dirname "${BASH_SOURCE[0]}")/schemathesis.toml" \
  run "$(dirname "${BASH_SOURCE[0]}")/../../contracts/openapi/$service/v1.yaml" \
  --url "$app/api/$service" --tls-verify false --header "$(cat "$work/auth")" \
  --exclude-checks unsupported_method --max-examples 100 --max-time 180 --continue-on-failure --no-color --generation-database none
accepted || fail "the token stopped working during the run"
