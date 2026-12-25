#!/bin/sh
# Copies MongoDB into files and back. Runs in the image of MongoDB, next to store.sh, which moves the files.
#   mongodb.sh full      everything, and what changed while it was copied
#   mongodb.sh log       what changed in the last quarter of an hour; every change can be applied twice
#   mongodb.sh restore   the files in $work; with $until (seconds since 1970) nothing that is newer
set -eu
work=${work:-/work}
umask 077
# Not on a command line, where others could read it.
cat >/tmp/access.yaml <<YAML
uri: "mongodb://$MONGO_HOST/?replicaSet=rs0&authSource=admin"
password: "$MONGO_PASSWORD"
YAML
access="--config=/tmp/access.yaml --username=$MONGO_USERNAME"

# log <since>: what changed from then on (seconds since 1970)
log() {
  # shellcheck disable=SC2086 # two options
  mongodump $access --db=local --collection=oplog.rs --out=/tmp/log \
    --query="{\"ts\": {\"\$gte\": {\"\$timestamp\": {\"t\": $1, \"i\": 0}}}, \"op\": {\"\$ne\": \"n\"}}"
  gzip -c /tmp/log/local/oplog.rs.bson >"$work/log-$(date -u +%Y%m%dT%H%M%SZ).gz"
}
admin() { mongosh --quiet --nodb --eval "const admin = connect('mongodb://$MONGO_HOST/admin?replicaSet=rs0')
  admin.auth(process.env.MONGO_USERNAME, process.env.MONGO_PASSWORD); $1"; }

case ${1:-} in
  full)
    begin=$(date +%s)
    # shellcheck disable=SC2086
    mongodump $access --gzip --archive="$work/full-$(date -u +%Y%m%dT%H%M%SZ).gz"
    sleep 1
    # A copy takes a while. With what changed meanwhile it is whole.
    log "$begin"
    ;;
  log) log "$(($(date +%s) - 900))" ;;
  restore)
    # The administrator is in the copy too, and is signed out when they come back. So somebody else does it, who
    # may also replay a log. Nothing else may be there: what is newer than the copy would stay.
    admin 'const name = "restorer", pwd = process.env.MONGO_PASSWORD;
      admin.getRole(name) || admin.createRole({ role: name, roles: ["root"],
        privileges: [{ resource: { anyResource: true }, actions: ["anyAction"] }] });
      admin.getUser(name) || admin.createUser({ user: name, pwd, roles: [name] });
      const own = ["admin", "config", "local"];
      for (const it of admin.adminCommand({ listDatabases: 1, nameOnly: true }).databases) {
        if (!own.includes(it.name)) admin.getSiblingDB(it.name).dropDatabase();
      }'
    access="--config=/tmp/access.yaml --username=restorer"
    # shellcheck disable=SC2086
    mongorestore $access --gzip --archive="$(ls "$work"/full-*.gz)"
    mkdir -p /tmp/nothing
    for file in "$work"/log-*.gz; do
      gunzip -c "$file" >/tmp/log.bson
      # shellcheck disable=SC2086
      mongorestore $access --oplogReplay --oplogFile=/tmp/log.bson ${until:+--oplogLimit=$until:0} /tmp/nothing
    done
    admin 'admin.dropUser("restorer"); admin.dropRole("restorer")'
    ;;
  *) sed -n '2,6p' "$0" >&2; exit 2 ;;
esac
