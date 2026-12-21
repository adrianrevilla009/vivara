#!/usr/bin/env bash
# Deletes the Prometheus and Alertmanager objects while the operator is still
# running. Their finalizers need the operator; removing it first leaves the
# namespace stuck in Terminating.
set -euo pipefail

context=${STACK_CONTEXT:?} namespace=${STACK_NAMESPACE:?}
kubectl --context "$context" -n "$namespace" delete prometheus,alertmanager --all \
  --ignore-not-found --timeout 120s
