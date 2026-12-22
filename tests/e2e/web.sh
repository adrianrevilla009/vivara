#!/usr/bin/env bash
# A person uses the web app: Keycloak's login page, the form, the list. Grafana
# then shows the browser and the service in one trace.
# Usage: web.sh     needs the web app and its services, the reference service and the observability group
set -euo pipefail
# shellcheck source=lib.sh
source "$(dirname "${BASH_SOURCE[0]}")/lib.sh"

say "sign in and register an item in a browser"
(cd "$(dirname "${BASH_SOURCE[0]}")/../../web" &&
  DEMO_PASSWORD=$(demo_password) TRACE_FILE="$work/trace" \
    npx playwright test journey --config playwright.cluster.config.ts --trace off)

trace=$(cat "$work/trace")
say "Grafana shows the browser's span in the trace of the service"
grafana_login
complete() {
  spans "$trace" && grep -qx 'web POST /v1/items' "$work/spans" && grep -qx 'reference POST /v1/items' "$work/spans"
}
eventually 90 complete || fail "trace $trace is incomplete: $(cat "$work/spans")"
say "trace $trace:"
cat "$work/spans"
