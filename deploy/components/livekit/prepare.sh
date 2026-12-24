#!/usr/bin/env bash
# The key that LiveKit and the video-sessions service sign tickets with: random, and in
# Kubernetes secrets only. The service copies it (deploy/components/video-sessions/prepare.sh).
set -euo pipefail
context=${STACK_CONTEXT:?} namespace=${STACK_NAMESPACE:?}
k() { kubectl --context "$context" -n "$namespace" "$@"; }

if ! k get secret livekit-key >/dev/null 2>&1; then
  secret=$(head -c 48 /dev/urandom | base64 | tr -d '/+=\n' | head -c 48)
  k create secret generic livekit-key --from-env-file=/dev/stdin <<<"key=vivara"$'\n'"secret=$secret"$'\n'"keys=vivara: $secret"
fi
