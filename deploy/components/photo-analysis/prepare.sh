#!/usr/bin/env bash
# Database and credentials, and signed images only (ADR 0006).
set -euo pipefail
context=${STACK_CONTEXT:?} namespace=${STACK_NAMESPACE:?}
scripts=$(cd "$(dirname "${BASH_SOURCE[0]}")/../../../tools/scripts" && pwd)

kubectl --context "$context" label namespace "$namespace" vivara.io/policy=enforce --overwrite
"$scripts/service-data.sh" database photo-analysis

# The model on this cluster when there is one, otherwise the stand-in. To choose another,
# create the secret first (docs/runbooks/food-model.md); it is never replaced here.
if ! kubectl --context "$context" -n "$namespace" get secret model >/dev/null 2>&1; then
  url=http://model-fake.vivara-model.svc:8080 name=stand-in
  if kubectl --context "$context" -n vivara-ollama get statefulset ollama >/dev/null 2>&1; then
    url=http://ollama.vivara-ollama.svc:11434 name=qwen3-vl:2b-instruct-q4_K_M
  fi
  kubectl --context "$context" -n "$namespace" create secret generic model --from-env-file=/dev/stdin <<EOF
provider=ollama
url=$url
name=$name
dollars-per-month=0
claude-api-key=
EOF
fi
