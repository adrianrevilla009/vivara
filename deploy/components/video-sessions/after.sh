#!/usr/bin/env bash
# The migrations have run, so Debezium can read the outbox. Events written before
# this point wait in the replication slot that prepare.sh created.
set -euo pipefail
scripts=$(cd "$(dirname "${BASH_SOURCE[0]}")/../../../tools/scripts" && pwd)
"$scripts/service-data.sh" connector video-sessions
