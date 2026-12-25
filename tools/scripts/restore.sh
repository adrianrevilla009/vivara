#!/usr/bin/env bash
# Brings PostgreSQL and MongoDB back from their backups, all databases together, and lets everything go on from there.
#   restore.sh [time]    to that time, such as 2026-12-24T10:30:00Z; without one to the end of the log
# What is in the databases now is lost. Services stop meanwhile. Afterwards they hear again what Kafka has told
# since that time, and people who were erased since then are forgotten again (ADR 0020).
# BEFORE_START names a command that runs when the data is back and nothing has started yet.
# ARCHIVE names the archive of PostgreSQL when even its Cluster object is gone.
# LOST says when the databases were lost, if they do not run any more and there is no time to go back to.
set -euo pipefail

context=k3d-vivara
k() { kubectl --context "$context" "$@"; }
psql() { k -n vivara-postgres exec -i vivara-1 -c postgres -- psql -U postgres -v ON_ERROR_STOP=1 -qAt -d "${1:-postgres}"; }
connect() { k -n vivara-connect exec -i deploy/debezium-connect -- curl -sS --fail-with-body "$@"; }
kafka() { k -n vivara-kafka exec -i vivara-combined-0 -c kafka -- "bin/$1.sh" --bootstrap-server localhost:9092 "${@:2}"; }
say() { echo "==> $*"; }
here=$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)
components=$(cd "$here/../../deploy/components" && pwd)

target=${1:-}
[[ -z $target ]] || target=$(date -u -d "$target" +%Y-%m-%dT%H:%M:%SZ)
cluster=$(k -n vivara-postgres get cluster.postgresql.cnpg.io vivara -o json 2>/dev/null || echo '{}')
noted() { jq -r --arg name "vivara.io/$1" '.metadata.annotations[$name] // empty' <<<"$cluster"; }
# Everything since then is heard again. Without a time: a little before the log can end, because repeating is harmless
# and a gap is not. A second attempt keeps what the first one noted.
since=$(noted restored-since)
if [[ -n $target ]]; then
  asked=$(date -u -d "$target" +%s)
elif [[ -n ${LOST:-} ]]; then
  asked=$(($(date -u -d "$LOST" +%s) - 600))
elif [[ -n $since ]] || psql <<<"SELECT 1" >/dev/null 2>&1; then
  asked=$(date -u -d "10 minutes ago" +%s)
else
  echo "PostgreSQL does not run. When was it lost? Set LOST, such as LOST=2026-12-24T10:30:00Z" >&2
  exit 1
fi
((${since:-$asked} < asked)) || since=$asked
begin=$SECONDS
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT

# every_app <command...>: calls it with the namespace and the name of everything that uses a database
every_app() {
  local ns name
  while read -r ns name; do
    "$@" "$ns" "$name" </dev/null
  done < <(
    k get rollouts.argoproj.io -A -o jsonpath='{range .items[*]}{.metadata.namespace} rollout.argoproj.io/{.metadata.name}{"\n"}{end}'
    echo vivara-keycloak deployment.apps/keycloak
  )
}
# How many pods there were stands on the object, so that a second attempt still knows it.
stop_app() {
  local had
  had=$(k -n "$1" get "$2" -o jsonpath='{.metadata.annotations.vivara\.io/replicas}')
  [[ -n $had ]] || k -n "$1" annotate "$2" "vivara.io/replicas=$(k -n "$1" get "$2" -o jsonpath='{.spec.replicas}')" >/dev/null
  k -n "$1" scale "$2" --replicas 0 >/dev/null
}
start_app() {
  local had
  had=$(k -n "$1" get "$2" -o jsonpath='{.metadata.annotations.vivara\.io/replicas}')
  k -n "$1" scale "$2" --replicas "${had:-1}" >/dev/null
  k -n "$1" annotate "$2" vivara.io/replicas- >/dev/null
}
# Pods of jobs that ended stay, and do nothing.
stopped() {
  local running=(--field-selector=status.phase=Running)
  k -n "$1" wait pod --all "${running[@]}" --for=delete --timeout 180s >/dev/null 2>&1 || true
  [[ -z $(k -n "$1" get pods "${running[@]}" -o name) ]] || { echo "pods of $1 do not stop" >&2; return 1; }
}
# again <times> <command...>: until it works, every three seconds
again() {
  local left=$1
  shift
  until "$@"; do
    ((--left > 0)) || { echo "gave up: $*" >&2; return 1; }
    sleep 3
  done
}
# finished <namespace> <job>
finished() {
  local ended='{.status.conditions[?(@.status=="True")].type}' end=$((SECONDS + 900))
  until [[ $(k -n "$1" get "job/$2" -o jsonpath="$ended") == *Complete* ]]; do
    if [[ $(k -n "$1" get "job/$2" -o jsonpath="$ended") == *Failed* ]] || ((SECONDS > end)); then
      echo "job $2 did not finish" >&2
      k -n "$1" logs "job/$2" --all-containers --tail 50 >&2 || true
      return 1
    fi
    sleep 3
  done
}
# Copies of a half restored MongoDB would be taken for good ones.
copies() {
  local job
  for job in mongodb-full mongodb-log; do
    k -n vivara-backup patch cronjob "$job" --type merge -p "{\"spec\": {\"suspend\": $1}}"
  done
}
has_mongodb() { k get namespace vivara-mongodb >/dev/null 2>&1; }
connectors() { connect http://localhost:8083/connectors | jq -r '.[]'; }

# The changes of MongoDB are stored every five minutes. What is asked for has to be among them.
if [[ -n $target ]] && has_mongodb; then
  reaches=$(k -n vivara-backup get cronjob mongodb-log -o jsonpath='{.status.lastSuccessfulTime}')
  if [[ -n $reaches ]] && (($(date -u -d "$reaches" +%s) - 30 < asked)); then
    echo "The log of MongoDB was last stored at $reaches. Wait for the next one, or ask for an earlier time." >&2
    exit 1
  fi
fi

say "everything that writes stops"
every_app stop_app
every_app stopped
idle() { connect "http://localhost:8083/connectors/$1/status" | jq -e '.connector.state == "STOPPED" and .tasks == []' >/dev/null; }
for name in $(connectors); do
  connect -X PUT "http://localhost:8083/connectors/$name/stop"
  again 30 idle "$name"
done

if has_mongodb; then
  copies true
  again 2 stopped vivara-backup
fi

say "PostgreSQL${target:+ as of $target}"
# After an attempt that failed the archive of the new cluster may hold no whole copy yet: the old one still counts.
archive=${ARCHIVE:-$(noted restored-from)}
archive=${archive:-$(jq -r '.spec.backup.barmanObjectStore.serverName // empty' <<<"$cluster")}
[[ -n $archive ]] || { echo "which archive? Set ARCHIVE" >&2; exit 1; }
lost=''
[[ -n $target ]] || lost=$(date -u -d "@$((since + 600))" +%Y-%m-%dT%H:%M:%SZ)
echo "from the archive $archive; if this fails before the new cluster is there, go on with ARCHIVE=$archive${lost:+ LOST=$lost}"
# It still runs? Then the last changes go to the archive too, and behind them one that is newer than any time asked for.
if psql <<<"SELECT pg_logical_emit_message(true, 'restore', ''); SELECT pg_switch_wal()" >/dev/null 2>&1; then
  last=$(psql <<<"SELECT pg_walfile_name(pg_current_wal_lsn() - 1)")
  for _ in {1..30}; do
    [[ $(psql <<<"SELECT last_archived_wal >= '$last' FROM pg_stat_archiver") != t ]] || break
    sleep 2
  done
fi
k -n vivara-postgres delete cluster.postgresql.cnpg.io vivara --ignore-not-found --cascade=foreground --timeout 300s
k -n vivara-postgres wait pvc --all --for=delete --timeout 180s 2>/dev/null || true
backup=$(sed "s/@archive@/vivara-$(date -u +%Y%m%d%H%M%S)/" "$components/backup/postgres.yaml")
TARGET=$target SINCE=$since OLD=$archive BACKUP=$backup yq '
  .metadata.annotations["vivara.io/restored-from"] = strenv(OLD) |
  .metadata.annotations["vivara.io/restored-since"] = strenv(SINCE) |
  .spec *= (strenv(BACKUP) | from_yaml).spec |
  .spec.bootstrap = {"recovery": {"source": "archive", "database": "vivara", "owner": "vivara"}} |
  .spec.externalClusters = [{"name": "archive", "barmanObjectStore":
    ((strenv(BACKUP) | from_yaml).spec.backup.barmanObjectStore | .serverName = strenv(OLD))}] |
  with(select(strenv(TARGET) != ""); .spec.bootstrap.recovery.recoveryTarget.targetTime = strenv(TARGET))
' "$components/postgres/manifests/cluster.yaml" |
  k -n vivara-postgres apply --server-side --force-conflicts -f -
k -n vivara-postgres wait cluster.postgresql.cnpg.io/vivara --for=condition=Ready --timeout 900s
# The new archive begins with a whole copy. From then on it is the one to come back from.
copy=$(k -n vivara-postgres create -o name -f - <<'YAML'
apiVersion: postgresql.cnpg.io/v1
kind: Backup
metadata: {generateName: after-restore-}
spec:
  method: barmanObjectStore
  cluster: {name: vivara}
YAML
)
k -n vivara-postgres wait "$copy" --for=jsonpath='{.status.phase}'=completed --timeout 900s
k -n vivara-postgres annotate cluster.postgresql.cnpg.io vivara vivara.io/restored-from-

if has_mongodb; then
  say "MongoDB${target:+ as of $target}"
  k -n vivara-mongodb rollout status statefulset/mongodb --timeout 300s
  STACK_CONTEXT=$context STACK_NAMESPACE=vivara-mongodb "$components/mongodb/after.sh"
  k -n vivara-backup delete job restore --ignore-not-found
  k -n vivara-backup get cronjob mongodb-full -o json | jq --arg until "${target:+$since}" '
    .spec.jobTemplate.spec.template.spec as $pod | $pod.containers[0] as $store | $pod.initContainers[0] as $mongodb |
    {apiVersion: "batch/v1", kind: "Job", metadata: {name: "restore", namespace: "vivara-backup"},
     spec: {backoffLimit: 0, template: {metadata: .spec.jobTemplate.spec.template.metadata, spec: ($pod + {
       initContainers: [$store + {command: ["/scripts/store.sh", "get", $until]}],
       containers: [$mongodb + {command: ["/scripts/mongodb.sh", "restore"], env: ($mongodb.env + [{name: "until", value: $until}])}]
     })}}}' | k apply -f -
  finished vivara-backup restore
  # The log begins anew behind a whole copy.
  k -n vivara-backup delete job mongodb-after-restore --ignore-not-found
  k -n vivara-backup create job mongodb-after-restore --from=cronjob/mongodb-full
  finished vivara-backup mongodb-after-restore
  copies false
fi

[[ -z ${BEFORE_START:-} ]] || $BEFORE_START

say "events go on from here"
# The slots went with the old database, and the places in the logs mean nothing in the new ones.
for name in $(connectors); do
  service=${name%-outbox}
  if [[ $(connect "http://localhost:8083/connectors/$name/config" | jq -r '."connector.class"') == *PostgresConnector ]]; then
    STACK_CONTEXT=$context STACK_NAMESPACE=vivara-$service "$here/service-data.sh" database "$service"
  fi
  connect -X DELETE "http://localhost:8083/connectors/$name/offsets" >/dev/null
  connect -X PUT "http://localhost:8083/connectors/$name/resume"
done
# Services know by the id which events they had, so hearing some of them again is harmless.
mapfile -t groups < <(kafka kafka-consumer-groups --list </dev/null | grep -v '^connect-' || true)
if [[ ${#groups[@]} -gt 0 ]]; then
  rewind() {
    # Kafka refuses while it still believes that somebody reads, and says so without an exit code.
    if ! kafka kafka-consumer-groups "${groups[@]/#/--group=}" --all-topics --reset-offsets \
      --to-datetime "$(date -u -d "@$((since - 300))" +%Y-%m-%dT%H:%M:%S.000)" --execute </dev/null >"$work/rewind" 2>&1 ||
      grep -qi error "$work/rewind"; then
      cat "$work/rewind" >&2
      return 1
    fi
  }
  again 30 rewind
fi

say "whoever was erased since then is forgotten again"
# The wishes are in Kafka too, where the restore did not reach them.
hear_wishes() {
  kafka kafka-console-consumer --topic vivara.privacy.erasure.v1 --from-beginning --timeout-ms 15000 \
    --formatter-property print.key=true --formatter-property print.timestamp=true --formatter-property print.value=false \
    </dev/null >"$work/wishes" 2>"$work/heard" || true
  # It always ends with a complaint about the time; only this line says that it read.
  grep -q 'Processed a total of' "$work/heard" || { cat "$work/heard" >&2; return 1; }
}
again 3 hear_wishes
wishes=$(sed -nE 's/^CreateTime:([0-9]+)[0-9]{3}\t([0-9a-f-]{36})$/\1 \2/p' "$work/wishes" | awk -v since="$since" '$1 >= since')
while read -r at person; do
  [[ -n $person ]] || continue
  psql identity <<SQL
INSERT INTO erasure (id, tenant_id, person_id, requested_at, round, asked_at)
VALUES (gen_random_uuid(), '00000000-0000-0000-0000-000000000000', '$person', to_timestamp($at), 1, now() - interval '2 hours')
ON CONFLICT (person_id) DO UPDATE SET round = 1, asked_at = excluded.asked_at, answered = '{}', finished_at = NULL;
SQL
done <<<"$wishes"
echo "$(awk 'NF' <<<"$wishes" | cut -d' ' -f2 | sort -u | wc -l) person(s)"

say "everything starts again"
start_app vivara-keycloak deployment.apps/keycloak
k -n vivara-keycloak rollout status deployment/keycloak --timeout 300s
start_others() { [[ $1 == vivara-keycloak ]] || start_app "$@"; }
every_app start_others
# What it says about its health may still be from before it stopped.
ready() { (($(k -n "$1" get "$2" -o jsonpath='{.status.readyReplicas}') > 0)); }
every_app again 200 ready
k -n vivara-postgres annotate cluster.postgresql.cnpg.io vivara vivara.io/restored-since- >/dev/null
echo "Delete the old copies in 14 days: docs/runbooks/backups.md"
say "done after $((SECONDS - begin)) seconds"
