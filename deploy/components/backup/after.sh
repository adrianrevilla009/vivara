#!/usr/bin/env bash
# PostgreSQL sends its log to the object store from now on, and a whole copy at once and every night. The operator
# does the work; the manifest of the component postgres says nothing about it, because it also runs without a store.
set -euo pipefail
context=${STACK_CONTEXT:?}
k() { kubectl --context "$context" -n vivara-postgres "$@"; }
here=$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)

# After a restore the archive has another name, which stays.
name=$(k get cluster vivara -o jsonpath='{.spec.backup.barmanObjectStore.serverName}')
sed "s/@archive@/${name:-vivara}/" "$here/postgres.yaml" | k patch cluster vivara --type merge --patch-file /dev/stdin
k apply -f "$here/schedule.yaml"
for _ in {1..90}; do
  phases=$(k get backups.postgresql.cnpg.io -o jsonpath='{.items[*].status.phase}')
  [[ " $phases " != *" completed "* ]] || break
  sleep "${STACK_RETRY_DELAY:-4}"
done
[[ " $phases " == *" completed "* ]] || { echo "the first backup of PostgreSQL is not complete: $phases" >&2; exit 1; }

if [[ -z $(kubectl --context "$context" -n vivara-backup get job mongodb-first --ignore-not-found -o name) ]]; then
  kubectl --context "$context" -n vivara-backup create job mongodb-first --from=cronjob/mongodb-full
  kubectl --context "$context" -n vivara-backup wait job/mongodb-first --for=condition=Complete --timeout 300s
fi

# Who was erased after a copy is known from this topic when the copy comes back: it lives longer than any copy.
topic=vivara.privacy.erasure.v1
kafka() { kubectl --context "$context" -n vivara-kafka exec vivara-combined-0 -c kafka -- "bin/$1.sh" --bootstrap-server localhost:9092 "${@:2}"; }
kafka kafka-topics --create --if-not-exists --topic "$topic" --partitions 3
kafka kafka-configs --alter --topic "$topic" --add-config "retention.ms=$((21 * 86400 * 1000))"
