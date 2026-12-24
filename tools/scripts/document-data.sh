#!/usr/bin/env bash
# Connects a service to MongoDB and Debezium, as service-data.sh does for PostgreSQL. Called by the
# hooks of its component, which pass STACK_CONTEXT and STACK_NAMESPACE.
#   document-data.sh replica-set            begins the replica set (once)
#   document-data.sh database <service>     user and secret of a service, and Debezium's user
#   document-data.sh connector <service>    outbox connector (create or update); run it before the service
#                                           starts, because the connector reads what happens from then on
#   document-data.sh disconnect <service>   remove the connector and its place in the log
# Passwords are random, live in Kubernetes secrets only and never reach a command line or a log.
set -euo pipefail

context=${STACK_CONTEXT:?} namespace=${STACK_NAMESPACE:?}
k() { kubectl --context "$context" "$@"; }
# mongo: runs the JavaScript on standard input as the administrator; an error in it fails.
mongo() {
  {
    echo 'const admin = connect("mongodb://127.0.0.1:27017/admin?directConnection=true");'
    echo 'admin.auth(process.env.MONGO_INITDB_ROOT_USERNAME, process.env.MONGO_INITDB_ROOT_PASSWORD);'
    cat
  } | k -n vivara-mongodb exec -i mongodb-0 -c mongodb -- sh -c 'cat >/tmp/run.$$ && mongosh --quiet --nodb /tmp/run.$$; code=$?; rm -f /tmp/run.$$; exit $code'
}
connect() { k -n vivara-connect exec -i deploy/debezium-connect -- curl -sS --fail-with-body "$@"; }
new_password() { head -c 32 /dev/urandom | base64 | tr -d '/+=\n' | head -c 32; }
secret() { k -n "$1" get secret "$2" -o "jsonpath={.data.$3}" | base64 -d; }

replica_set() {
  mongo <<'JS'
try {
  admin.adminCommand({ replSetGetStatus: 1 }).ok || quit(1);
} catch (error) {
  if (error.codeName !== "NotYetInitialized") throw error;
  // The whole name: the pod finds it in its own /etc/hosts and knows itself after a restart, without DNS.
  const host = "mongodb-0.mongodb.vivara-mongodb.svc.cluster.local:27017";
  admin.adminCommand({ replSetInitiate: { _id: "rs0", members: [{ _id: 0, host }] } });
}
for (let i = 0; i < 60 && !admin.hello().isWritablePrimary; i++) sleep(1000);
if (!admin.hello().isWritablePrimary) throw new Error("the replica set has no primary");
JS
}

# user <name> <password> <role> <database>: creates the user or gives it this password and role
user() {
  cat <<JS
{
  const user = { pwd: "$2", roles: [{ role: "$3", db: "$4" }] };
  if (admin.getUser("$1")) admin.updateUser("$1", user);
  else admin.createUser({ user: "$1", ...user });
}
JS
}

database() {
  local password
  if ! k -n "$namespace" get secret database >/dev/null 2>&1; then
    password=$(new_password)
    user "$1" "$password" readWrite "$1" | mongo
    k -n "$namespace" create secret generic database --from-env-file=/dev/stdin \
      <<<"uri=mongodb://$1:$password@mongodb-0.mongodb.vivara-mongodb.svc.cluster.local:27017/?replicaSet=rs0&authSource=admin&serverSelectionTimeoutMS=5000"
  fi
  # Debezium has one name and one password for every store. Here it reads the outbox and nothing else.
  password=$(secret vivara-connect cdc password)
  {
    cat <<JS
{
  const service = admin.getSiblingDB("$1");
  if (!service.getCollectionNames().includes("outbox")) service.createCollection("outbox");
  const privileges = [
    { resource: { db: "$1", collection: "outbox" }, actions: ["find", "changeStream"] },
    { resource: { db: "$1", collection: "" }, actions: ["listCollections"] },
  ];
  if (admin.getRole("outbox_$1")) admin.updateRole("outbox_$1", { privileges });
  else admin.createRole({ role: "outbox_$1", privileges, roles: [] });
  const read = { role: "outbox_$1", db: "admin" };
  if (admin.getUser("vivara_cdc")) {
    admin.changeUserPassword("vivara_cdc", "$password");
    admin.grantRolesToUser("vivara_cdc", [read]);
  } else admin.createUser({ user: "vivara_cdc", pwd: "$password", roles: [read] });
}
JS
  } | mongo
}

connector() {
  local i answer url="http://localhost:8083/connectors/$1-outbox"
  answer=$(sed -e "s/@service@/$1/g" "$(dirname "${BASH_SOURCE[0]}")/document-connector.json" |
    connect -X PUT -H 'Content-Type: application/json' --data-binary @- "$url/config") || {
    echo "$answer" >&2 # why it was refused; it holds no password
    return 1
  }
  for ((i = 0; i < 30; i++)); do
    if connect "$url/status" 2>/dev/null |
      jq -e '.connector.state == "RUNNING" and (.tasks | length > 0 and all(.state == "RUNNING"))' >/dev/null; then
      return 0
    fi
    sleep "${STACK_RETRY_DELAY:-2}"
  done
  connect "$url/status" >&2
  return 1
}

disconnect() {
  local i answer url="http://localhost:8083/connectors/$1-outbox"
  # The service has stopped: Debezium reads what is left within seconds. Its place in the log goes too,
  # because the log does not keep it for long.
  sleep "$((${STACK_RETRY_DELAY:-2} * 5))"
  if ! answer=$(connect -X PUT "$url/stop"); then
    [[ $answer == *'"error_code":404'* ]] && return 0
    echo "$answer" >&2
    return 1
  fi
  for ((i = 0; i < 15; i++)); do
    if answer=$(connect -X DELETE "$url/offsets" 2>&1); then
      connect -X DELETE "$url"
      return 0
    fi
    sleep "${STACK_RETRY_DELAY:-2}"
  done
  # It stays, stopped: without it nobody would know that a new one begins at the old place.
  echo "$answer" >&2
  return 1
}

command=${1:-} service=${2:-}
if [[ $command != replica-set && ! $service =~ ^[a-z][a-z0-9-]{1,38}[a-z0-9]$ ]]; then
  sed -n '2,10p' "$0" >&2
  exit 2
fi
case $command in
  replica-set) replica_set ;;
  database) database "$service" ;;
  connector) connector "$service" ;;
  disconnect) disconnect "$service" ;;
  *) sed -n '2,10p' "$0" >&2; exit 2 ;;
esac
