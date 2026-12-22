#!/usr/bin/env bash
# Signed images only (ADR 0006).
set -euo pipefail
kubectl --context "${STACK_CONTEXT:?}" label namespace "${STACK_NAMESPACE:?}" vivara.io/policy=enforce --overwrite
