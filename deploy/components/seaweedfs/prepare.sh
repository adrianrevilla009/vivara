#!/usr/bin/env bash
# The key that backups are written with: random, and in a Kubernetes secret only. It opens one bucket.
set -euo pipefail
context=${STACK_CONTEXT:?} namespace=${STACK_NAMESPACE:?}
k() { kubectl --context "$context" -n "$namespace" "$@"; }
random() { head -c 96 /dev/urandom | base64 | tr -d '/+=\n' | head -c "$1"; }

k get secret backups >/dev/null 2>&1 && exit 0
id=$(random 20) key=$(random 40)
identities='{"identities": [{"name": "backups", "credentials": [{"accessKey": "'$id'", "secretKey": "'$key'"}],
  "actions": ["Read:backups", "Write:backups", "List:backups", "Tagging:backups"]}]}'
k create secret generic backups --from-env-file=/dev/stdin \
  <<<"id=$id"$'\n'"key=$key"$'\n'"s3.json=$(tr -d '\n' <<<"$identities")"
