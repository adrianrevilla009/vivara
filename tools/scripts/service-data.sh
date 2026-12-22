#!/usr/bin/env bash
# Connects a service to PostgreSQL and Debezium. Called by the hooks of its
# component, which pass STACK_CONTEXT and STACK_NAMESPACE.
#   service-data.sh cdc-role              role and secret Debezium connects with
#   service-data.sh database <service> [--no-events]   database, role and secret of a service, and its
#                                         replication slot unless it publishes no events
#   service-data.sh connector <service>   outbox connector (create or update)
#   service-data.sh disconnect <service>  remove the connector and its slot
# Passwords are random, live in Kubernetes secrets only and never reach a
# command line or a log.
set -euo pipefail

context=${STACK_CONTEXT:?} namespace=${STACK_NAMESPACE:?}
k() { kubectl --context "$context" "$@"; }
# psql [database]: runs the SQL on standard input as the superuser
psql() { k -n vivara-postgres exec -i vivara-1 -c postgres -- psql -U postgres -v ON_ERROR_STOP=1 -qAt -d "${1:-postgres}"; }
connect() { k -n vivara-connect exec -i deploy/debezium-connect -- curl -sS --fail-with-body "$@"; }

new_password() { head -c 32 /dev/urandom | base64 | tr -d '/+=\n' | head -c 32; }

# save_secret <name> <username> <password>
save_secret() {
  k -n "$namespace" create secret generic "$1" --from-env-file=/dev/stdin <<<"username=$2"$'\n'"password=$3"
}

# role <name> <options> <password>
role() {
  psql postgres <<SQL
SELECT 'CREATE ROLE "$1"' WHERE NOT EXISTS (SELECT FROM pg_roles WHERE rolname = '$1') \\gexec
SET log_statement = 'none';
ALTER ROLE "$1" LOGIN $2 PASSWORD '$3';
SQL
}

cdc_role() {
  k -n "$namespace" get secret cdc >/dev/null 2>&1 && return 0
  local password
  password=$(new_password)
  role vivara_cdc REPLICATION "$password"
  save_secret cdc vivara_cdc "$password"
}

database() {
  local db=$1 password
  psql postgres <<SQL
SELECT 'CREATE DATABASE "$db"' WHERE NOT EXISTS (SELECT FROM pg_database WHERE datname = '$db') \\gexec
SQL
  if ! k -n "$namespace" get secret database >/dev/null 2>&1; then
    password=$(new_password)
    # No superuser and no BYPASSRLS: row-level security must apply to it.
    role "$db" "NOSUPERUSER NOBYPASSRLS NOREPLICATION" "$password"
    save_secret database "$db" "$password"
  fi
  psql postgres <<SQL
ALTER DATABASE "$db" OWNER TO "$db";
REVOKE CONNECT ON DATABASE "$db" FROM PUBLIC;
SQL
  # A slot that nobody reads would keep the write-ahead log growing.
  [[ ${2:-} != --no-events ]] || return 0
  psql postgres <<<"GRANT CONNECT ON DATABASE \"$db\" TO vivara_cdc"
  # Before the service takes its first request: events written while Debezium
  # is not connected yet wait in the slot instead of being lost. The publication
  # comes first (the outbox migration adds its table): Debezium fails on changes
  # that are older than the publication it reads.
  psql "$db" >/dev/null <<SQL
SELECT 'CREATE PUBLICATION outbox WITH (publish = ''insert'')'
WHERE NOT EXISTS (SELECT FROM pg_publication WHERE pubname = 'outbox') \\gexec
ALTER PUBLICATION outbox OWNER TO "$db";
SELECT pg_create_logical_replication_slot('${db//-/_}_outbox', 'pgoutput')
WHERE NOT EXISTS (SELECT FROM pg_replication_slots WHERE slot_name = '${db//-/_}_outbox');
SQL
}

connector_config() {
  sed -e "s/@service@/$1/g" -e "s/@slot@/${1//-/_}_outbox/g" "$(dirname "${BASH_SOURCE[0]}")/outbox-connector.json"
}

connector() {
  local i
  connector_config "$1" | connect -X PUT -H 'Content-Type: application/json' --data-binary @- \
    "http://localhost:8083/connectors/$1-outbox/config" >/dev/null
  for ((i = 0; i < 30; i++)); do
    if connect "http://localhost:8083/connectors/$1-outbox/status" 2>/dev/null |
      jq -e '.connector.state == "RUNNING" and (.tasks | length > 0 and all(.state == "RUNNING"))' >/dev/null; then
      return 0
    fi
    sleep "${STACK_RETRY_DELAY:-2}"
  done
  connect "http://localhost:8083/connectors/$1-outbox/status" >&2
  return 1
}

disconnect() {
  local slot="${1//-/_}_outbox" end i
  # The service has stopped: let Debezium read what is left before the slot goes.
  end=$(psql postgres <<<"SELECT pg_current_wal_lsn()")
  for ((i = 0; i < 30; i++)); do
    [[ -n $(psql postgres <<<"SELECT 1 FROM pg_replication_slots WHERE slot_name = '$slot' AND active AND confirmed_flush_lsn < '$end'") ]] || break
    sleep "${STACK_RETRY_DELAY:-2}"
  done
  connect -X DELETE "http://localhost:8083/connectors/$1-outbox" || true
  for ((i = 0; i < 30; i++)); do
    # The slot can be dropped once Debezium has let go of it.
    psql postgres <<<"SELECT pg_drop_replication_slot(slot_name) FROM pg_replication_slots WHERE slot_name = '$slot' AND NOT active" >/dev/null
    [[ -n $(psql postgres <<<"SELECT 1 FROM pg_replication_slots WHERE slot_name = '$slot'") ]] || return 0
    sleep "${STACK_RETRY_DELAY:-2}"
  done
  echo "slot $slot is still in use" >&2
  return 1
}

command=${1:-} service=${2:-} option=${3:-}
if [[ $command != cdc-role && ! $service =~ ^[a-z][a-z0-9-]{1,38}[a-z0-9]$ || ! $option =~ ^(--no-events)?$ ]]; then
  sed -n '2,10p' "$0" >&2
  exit 2
fi
case $command in
  cdc-role) cdc_role ;;
  database) database "$service" "$option" ;;
  connector) connector "$service" ;;
  disconnect) disconnect "$service" ;;
  *) sed -n '2,10p' "$0" >&2; exit 2 ;;
esac
