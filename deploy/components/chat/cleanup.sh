#!/usr/bin/env bash
# Stops the service, lets Debezium publish what is left, then removes the connector.
set -euo pipefail
context=${STACK_CONTEXT:?} namespace=${STACK_NAMESPACE:?}
kubectl --context "$context" -n "$namespace" delete rollout chat --ignore-not-found --cascade=foreground --timeout 120s
scripts=$(cd "$(dirname "${BASH_SOURCE[0]}")/../../../tools/scripts" && pwd)
"$scripts/document-data.sh" disconnect chat
