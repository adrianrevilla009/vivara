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
say "fuzz $service"
# Tokens live five minutes, so the run stops well before that. The gateway
# certificate is self-signed in CI. It writes only to the demo tenant.
schemathesis run "$(dirname "${BASH_SOURCE[0]}")/../../contracts/openapi/$service/v1.yaml" \
  --url "$app/api/$service" --tls-verify false --header "$(cat "$work/auth")" \
  --exclude-checks unsupported_method --max-examples 100 --max-time 180 --continue-on-failure --no-color --generation-database none
