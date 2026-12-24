#!/usr/bin/env bash
# Stops the service, lets Debezium publish what is left, then removes the
# connector and its slot: an unread slot would keep the write-ahead log growing.
set -euo pipefail
context=${STACK_CONTEXT:?} namespace=${STACK_NAMESPACE:?}
kubectl --context "$context" -n "$namespace" delete rollout video-sessions --ignore-not-found --cascade=foreground --timeout 120s
scripts=$(cd "$(dirname "${BASH_SOURCE[0]}")/../../../tools/scripts" && pwd)
"$scripts/service-data.sh" disconnect video-sessions
