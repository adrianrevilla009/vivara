#!/usr/bin/env bash
# The key of the object store and the administrator of MongoDB, where the jobs and PostgreSQL can read them.
set -euo pipefail
context=${STACK_CONTEXT:?} namespace=${STACK_NAMESPACE:?}
k() { kubectl --context "$context" "$@"; }
secret() { k -n "$1" get secret "$2" -o "jsonpath={.data.$3}" | base64 -d; }
# save <namespace> <name>: from lines of name=value on standard input
save() { k -n "$1" create secret generic "$2" --from-env-file=/dev/stdin --dry-run=client -o yaml | k apply -f - >/dev/null; }

store="id=$(secret vivara-seaweedfs backups id)"$'\n'"key=$(secret vivara-seaweedfs backups key)"
save vivara-postgres backups <<<"$store"
save "$namespace" backups <<<"$store"
save "$namespace" mongodb <<<"username=$(secret vivara-mongodb mongodb username)"$'\n'"password=$(secret vivara-mongodb mongodb password)"
