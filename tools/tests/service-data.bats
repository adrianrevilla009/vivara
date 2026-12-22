#!/usr/bin/env bats
# service-data.sh against a fake kubectl (step 1.19). The e2e workflow runs it
# against real PostgreSQL and Debezium.

setup() {
  script="$BATS_TEST_DIRNAME/../scripts/service-data.sh"
  export FAKE="$BATS_TEST_TMPDIR/fake" STACK_CONTEXT=k3d-vivara STACK_NAMESPACE=vivara-billing STACK_RETRY_DELAY=0
  mkdir -p "$FAKE/bin"
  export PATH="$FAKE/bin:$PATH"
  cat >"$FAKE/bin/kubectl" <<'SH'
#!/usr/bin/env bash
echo "kubectl $*" >>"$FAKE/calls"
args=" $* "
case $args in
  *" get secret "*) n=${args#* get secret }; [[ -e $FAKE/secret-${n%% *} ]] ;;
  *" create secret generic "*) n=${args#* generic }; cat >"$FAKE/secret-${n%% *}" ;;
  *" psql "*) cat >>"$FAKE/sql" ;;
  *"/status "*) echo '{"connector":{"state":"RUNNING"},"tasks":[{"state":"'"${TASK_STATE:-RUNNING}"'"}]}' ;;
  *" PUT "*) cat >"$FAKE/connector.json" ;;
esac
SH
  chmod +x "$FAKE/bin/kubectl"
}

@test "database creates a role that cannot bypass row-level security, and its secret" {
  "$script" database billing
  grep -q 'ALTER ROLE "billing" LOGIN NOSUPERUSER NOBYPASSRLS NOREPLICATION PASSWORD' "$FAKE/sql"
  grep -q 'REVOKE CONNECT ON DATABASE "billing" FROM PUBLIC' "$FAKE/sql"
  grep -qx 'username=billing' "$FAKE/secret-database"
  password=$(sed -n 's/^password=//p' "$FAKE/secret-database")
  [ "${#password}" -ge 24 ]
  grep -qF "PASSWORD '$password'" "$FAKE/sql"
  # Never on a command line, where other processes could read it.
  run grep -F "$password" "$FAKE/calls"
  [ "$status" -ne 0 ]
}

@test "a service without events gets no replication slot and stays closed to Debezium" {
  "$script" database audit --no-events
  grep -q 'ALTER ROLE "audit" LOGIN' "$FAKE/sql"
  run grep -E 'replication_slot|vivara_cdc|PUBLICATION' "$FAKE/sql"
  [ "$status" -ne 0 ]
  "$script" database billing
  grep -q 'billing_outbox' "$FAKE/sql"
  grep -q 'TO vivara_cdc' "$FAKE/sql"
  run "$script" database billing --unknown
  [ "$status" -eq 2 ]
}

@test "an existing secret keeps its password" {
  "$script" database billing
  cp "$FAKE/secret-database" "$FAKE/before"
  : >"$FAKE/sql"
  "$script" database billing
  cmp "$FAKE/secret-database" "$FAKE/before"
  run grep PASSWORD "$FAKE/sql"
  [ "$status" -ne 0 ]
}

@test "the connector gets a valid slot name and no password" {
  "$script" connector food-catalog
  [ "$(jq -r '."slot.name"' "$FAKE/connector.json")" = food_catalog_outbox ]
  [ "$(jq -r '."database.dbname"' "$FAKE/connector.json")" = food-catalog ]
  # shellcheck disable=SC2016 # Connect replaces it
  [ "$(jq -r '."database.password"' "$FAKE/connector.json")" = '${env:CDC_PASSWORD}' ]
}

@test "a connector whose task fails is reported" {
  TASK_STATE=FAILED run "$script" connector billing
  [ "$status" -eq 1 ]
  [[ $output == *FAILED* ]]
}

@test "bad service names are refused before anything runs" {
  for name in "" "Billing" "a; DROP" "x\"y"; do
    run "$script" database "$name"
    [ "$status" -eq 2 ]
  done
  [ ! -e "$FAKE/calls" ]
}
