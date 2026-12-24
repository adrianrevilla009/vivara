#!/usr/bin/env bash
# Database and credentials, the key of LiveKit, and signed images only (ADR 0006).
set -euo pipefail
context=${STACK_CONTEXT:?} namespace=${STACK_NAMESPACE:?}
scripts=$(cd "$(dirname "${BASH_SOURCE[0]}")/../../../tools/scripts" && pwd)

kubectl --context "$context" label namespace "$namespace" vivara.io/policy=enforce --overwrite
"$scripts/service-data.sh" database video-sessions

# LiveKit's own copy decides: it is made first, and stays as long as this service needs it.
kubectl --context "$context" -n vivara-livekit get secret livekit-key -o json |
  jq '{apiVersion, kind, type, data: (.data | {key, secret}), metadata: {name: "livekit"}}' |
  kubectl --context "$context" -n "$namespace" apply -f -
