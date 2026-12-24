#!/usr/bin/env bats
# document-data.sh against a fake kubectl. The e2e workflow runs it against real MongoDB and Debezium.

setup() {
  script="$BATS_TEST_DIRNAME/../scripts/document-data.sh"
  export FAKE="$BATS_TEST_TMPDIR/fake" STACK_CONTEXT=k3d-vivara STACK_NAMESPACE=vivara-chat STACK_RETRY_DELAY=0
  mkdir -p "$FAKE/bin"
  export PATH="$FAKE/bin:$PATH"
  cat >"$FAKE/bin/kubectl" <<'SH'
#!/usr/bin/env bash
echo "kubectl $*" >>"$FAKE/calls"
args=" $* "
case $args in
  *" get secret cdc -o "*) printf 'cdc-secret' | base64 ;;
  *" get secret "*) n=${args#* get secret }; [[ -e $FAKE/secret-${n%% *} ]] ;;
  *" create secret generic "*) n=${args#* generic }; cat >"$FAKE/secret-${n%% *}" ;;
  *" exec -i mongodb-0 "*) cat >>"$FAKE/js" ;;
  *"/status "*) echo '{"connector":{"state":"RUNNING"},"tasks":[{"state":"'"${TASK_STATE:-RUNNING}"'"}]}' ;;
  *" --data-binary "*) cat >"$FAKE/connector.json"; [[ -z ${REFUSE:-} ]] || { echo "$REFUSE"; exit 22; } ;;
  *"/stop "*) [[ -z ${STOP:-} ]] || { echo "$STOP"; exit 22; } ;;
  *"/offsets "*) [[ -z ${KEEP_OFFSETS:-} ]] || { echo "still running"; exit 22; } ;;
esac
SH
  chmod +x "$FAKE/bin/kubectl"
}

@test "a service gets a user for its own database, and passwords stay off command lines" {
  "$script" database chat
  grep -qF 'roles: [{ role: "readWrite", db: "chat" }]' "$FAKE/js"
  password=$(sed -n 's/^uri=mongodb:\/\/chat:\([^@]*\)@.*/\1/p' "$FAKE/secret-database")
  [ "${#password}" -ge 24 ]
  grep -qF "pwd: \"$password\"" "$FAKE/js"
  run grep -E "$password|cdc-secret" "$FAKE/calls"
  [ "$status" -ne 0 ]
}

@test "Debezium may read the outbox and nothing more" {
  "$script" database chat
  grep -qF 'db: "chat", collection: "outbox" }, actions: ["find", "changeStream"]' "$FAKE/js"
  [ "$(grep -c '"find"' "$FAKE/js")" -eq 1 ]
  run grep -qF 'role: "read"' "$FAKE/js"
  [ "$status" -ne 0 ]
  [ "$(grep -c readWrite "$FAKE/js")" -eq 1 ]
}

@test "an existing secret keeps its password" {
  "$script" database chat
  cp "$FAKE/secret-database" "$FAKE/before"
  "$script" database chat
  cmp "$FAKE/secret-database" "$FAKE/before"
}

@test "the connector reads the outbox of the service and holds no password" {
  "$script" connector food-chat
  [ "$(jq -r '."collection.include.list"' "$FAKE/connector.json")" = food-chat.outbox ]
  # shellcheck disable=SC2016 # Connect replaces it
  [ "$(jq -r '."mongodb.password"' "$FAKE/connector.json")" = '${env:CDC_PASSWORD}' ]
}

@test "a connector whose task fails is reported" {
  TASK_STATE=FAILED run "$script" connector chat
  [ "$status" -eq 1 ]
  [[ $output == *FAILED* ]]
}

@test "Connect says why it refuses a connector" {
  REFUSE='{"message":"no such database"}' run "$script" connector chat
  [ "$status" -eq 1 ]
  [[ $output == *"no such database"* ]]
}

@test "a connector that was never there is no failure, and one that cannot be asked is" {
  STOP='{"error_code":404,"message":"Unknown connector"}' run "$script" disconnect chat
  [ "$status" -eq 0 ]
  STOP='{"error_code":500,"message":"broken"}' run "$script" disconnect chat
  [ "$status" -eq 1 ]
  [[ $output == *broken* ]]
}

@test "a connector whose place in the log stays is not removed" {
  KEEP_OFFSETS=1 run "$script" disconnect chat
  [ "$status" -eq 1 ]
  [[ $output == *"still running"* ]]
  run grep -qE 'DELETE .*chat-outbox$' "$FAKE/calls"
  [ "$status" -ne 0 ]
}

@test "disconnecting forgets the place in the log before the connector goes" {
  "$script" disconnect chat
  run grep -oE 'PUT .*/stop|DELETE .*' "$FAKE/calls"
  [[ ${lines[0]} == *chat-outbox/stop ]]
  [[ ${lines[1]} == *chat-outbox/offsets ]]
  [[ ${lines[2]} == *chat-outbox ]]
}

@test "bad service names are refused before anything runs" {
  for name in "" "Chat" "a; drop" "x\"y"; do
    run "$script" database "$name"
    [ "$status" -eq 2 ]
  done
  [ ! -e "$FAKE/calls" ]
}
