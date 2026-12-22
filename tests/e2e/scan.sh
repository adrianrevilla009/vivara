#!/usr/bin/env bash
# Passive security scan of the web app: headers, cookies, leaks. It attacks
# nothing. Accepted findings are in zap.conf.
# Usage: scan.sh     needs the web app and Docker
set -euo pipefail
here=$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)
# shellcheck source=../../tools/versions.env
source "$here/../../tools/versions.env"

docker run --rm --network host --add-host app.vivara.localhost:127.0.0.1 \
  --volume "$here/zap.conf:/zap/wrk/zap.conf:ro" "ghcr.io/zaproxy/zaproxy:$ZAPROXY_VERSION" \
  zap-baseline.py -t https://app.vivara.localhost -c zap.conf -m 1
