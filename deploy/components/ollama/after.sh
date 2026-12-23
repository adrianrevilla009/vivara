#!/usr/bin/env bash
# Fetches the model that the evaluation measured (docs/evaluation/), 1.9 GB, unless it is there.
set -euo pipefail
context=${STACK_CONTEXT:?} namespace=${STACK_NAMESPACE:?}
kubectl --context "$context" -n "$namespace" exec statefulset/ollama -- \
  sh -c 'ollama list | grep -qF "$1" || ollama pull "$1" >/dev/null' sh qwen3-vl:2b-instruct-q4_K_M
