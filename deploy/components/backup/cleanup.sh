#!/usr/bin/env bash
# Without a store the log would wait for one and fill the disk.
set -euo pipefail
context=${STACK_CONTEXT:?}
k() { kubectl --context "$context" -n vivara-postgres "$@"; }
k delete scheduledbackup vivara --ignore-not-found
k patch cluster vivara --type json -p '[{"op": "remove", "path": "/spec/backup"}]' || true
k delete secret backups --ignore-not-found
