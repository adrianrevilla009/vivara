#!/usr/bin/env bash
# Database and credentials, and signed images only (ADR 0006). The connector comes before the service:
# it reads what is written from then on.
set -euo pipefail
context=${STACK_CONTEXT:?} namespace=${STACK_NAMESPACE:?}
scripts=$(cd "$(dirname "${BASH_SOURCE[0]}")/../../../tools/scripts" && pwd)

kubectl --context "$context" label namespace "$namespace" vivara.io/policy=enforce --overwrite
"$scripts/document-data.sh" database chat
"$scripts/document-data.sh" connector chat
