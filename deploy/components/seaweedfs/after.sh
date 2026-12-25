#!/usr/bin/env bash
# The bucket of the backups; its key may not create one.
set -euo pipefail
context=${STACK_CONTEXT:?} namespace=${STACK_NAMESPACE:?}
shell() { kubectl --context "$context" -n "$namespace" exec -i seaweedfs-0 -- weed shell; }
for _ in {1..20}; do
  buckets=$(shell <<<"s3.bucket.list" 2>/dev/null || true)
  [[ $buckets != *backups* ]] || exit 0
  shell <<<"s3.bucket.create -name backups" >/dev/null 2>&1 || true
  sleep "${STACK_RETRY_DELAY:-3}"
done
echo "the bucket was not created" >&2
exit 1
