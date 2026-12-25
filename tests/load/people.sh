# shellcheck shell=bash
# shellcheck disable=SC2154 # work and app come from lib.sh
# People of one centre for the load tests, with a past in the databases; source it after ../e2e/lib.sh.
PEOPLE=${PEOPLE:-60} DAYS=${DAYS:-180}
tenant=$(cat /proc/sys/kernel/random/uuid)
sql() { k -n vivara-postgres exec -i vivara-1 -c postgres -- psql -U postgres -d "$1" -v ON_ERROR_STOP=1 -qAt; }
# The first person plans the classes; the others only book.
planner() {
  local token
  token=$(http "https://auth.vivara.localhost/realms/vivara/protocol/openid-connect/token" \
    -d grant_type=password -d client_id=vivara-e2e -d username=load-1 --data-urlencode "password@$work/people-password" |
    jq -er .access_token) || return 1
  echo "Authorization: Bearer $token" >"$work/auth"
}
plan() { api --fail-with-body "$app/api/booking/v1/$1" -H "Idempotency-Key: plan-$RANDOM-$RANDOM" --json "$2" | jq -r .id; }

make_people() {
  create_test_client
  head -c 24 /dev/urandom | base64 | tr -d '/+=\n' >"$work/people-password"
  jq -n --argjson people "$PEOPLE" --arg tenant "$tenant" --rawfile password "$work/people-password" '{ifResourceExists: "FAIL",
    users: [range(1; $people + 1) | {username: "load-\(.)", email: "load-\(.)@example.com", emailVerified: true, enabled: true,
      firstName: "Load", lastName: "Test", credentials: [{type: "password", value: $password}],
      attributes: {tid: [$tenant], tz: ["Europe/Madrid"], tenant_locale: ["en"], role: [if . == 1 then "ADMIN" else "CLIENT" end],
        perms: (if . == 1 then ["classes:manage"] else [] end)}}]}' |
    k -n vivara-keycloak exec -i deploy/keycloak -- /opt/keycloak/bin/kcadm.sh create partialImport -r vivara -f - --config /tmp/kcadm.config
  k -n vivara-keycloak exec deploy/keycloak -- /opt/keycloak/bin/kcadm.sh get users -r vivara -q search=load- -q max=1000 \
    --fields id --format csv --noquotes --config /tmp/kcadm.config >"$work/ids"
  [[ $(wc -l <"$work/ids") == "$PEOPLE" ]] || fail "Keycloak did not take the people"
}

# Everybody has kept a diary for half a year: four entries a day, the sums of which the query service already knows.
make_diaries() {
  local ids
  ids=$(sed "s/.*/('&'::uuid)/" "$work/ids" | paste -sd,)
  sql nutrition <<SQL
INSERT INTO health_consent SELECT id, '00000000-0000-0000-0000-000000000000', 1, now() FROM (VALUES $ids) AS person(id);
INSERT INTO diary_day SELECT '$tenant', id, current_date - day, 4 FROM (VALUES $ids) AS person(id), generate_series(1, $DAYS) day;
INSERT INTO diary_entry (id, tenant_id, person_id, date, meal, kind, name, nutrients, logged_at)
SELECT gen_random_uuid(), '$tenant', id, current_date - day, (ARRAY['BREAKFAST', 'LUNCH', 'SNACK', 'DINNER'])[meal], 'QUICK', 'Before',
  jsonb_build_object('energyKcal', 100 * meal + day), now() - day * interval '1 day'
FROM (VALUES $ids) AS person(id), generate_series(1, $DAYS) day, generate_series(1, 4) meal;
ANALYZE;
SQL
  sql query-service <<SQL
INSERT INTO nutrition_day SELECT '$tenant', id, current_date - day, 4, 4, jsonb_build_object('energyKcal', 1000 + 4 * day), '{}'
FROM (VALUES $ids) AS person(id), generate_series(1, $DAYS) day;
ANALYZE;
SQL
}

# Six classes a day in the next four weeks.
make_classes() {
  local place room type day hour
  planner || fail "nobody can plan classes"
  api --fail-with-body -X PUT "$app/api/booking/v1/policy" --json '{"mostUpcoming": 100, "strikes": 0}' -o /dev/null
  place=$(plan locations '{"name": "Load", "timeZone": "Europe/Madrid"}')
  room=$(plan "locations/$place/rooms" '{"name": "Big", "capacity": 500}')
  type=$(plan class-types '{"name": "Load", "minutes": 60, "capacity": 500, "opensHoursBefore": 672, "cancelHoursBefore": 0, "waitlist": 0}')
  for day in MONDAY TUESDAY WEDNESDAY THURSDAY FRIDAY SATURDAY SUNDAY; do
    for hour in 07 09 11 17 19 21; do
      plan weekly-classes "{\"typeId\": \"$type\", \"roomId\": \"$room\", \"day\": \"$day\", \"time\": \"$hour:00\", \"from\": \"$(date +%F)\"}" >/dev/null
    done
  done
  api --fail-with-body "$app/api/booking/v1/classes?from=$(date -u -d '1 day' +%Y-%m-%dT%H:%M:%SZ)&to=$(date -u -d '27 days' +%Y-%m-%dT%H:%M:%SZ)" |
    jq '[.items[].id]' >"$work/classes.json"
  [[ $(jq length "$work/classes.json") -gt 100 ]] || fail "there are too few classes"
}

# The query service holds the same number of entries and the same energy for every person and day as the diary.
same_days() {
  sql nutrition <<<"SELECT person_id, date, count(*), sum((nutrients->>'energyKcal')::numeric)::bigint
    FROM diary_entry WHERE tenant_id = '$tenant' GROUP BY 1, 2 ORDER BY 1, 2" >"$work/diary"
  sql query-service <<<"SELECT person_id, date, entries, (totals->>'energyKcal')::numeric::bigint
    FROM nutrition_day WHERE tenant_id = '$tenant' AND entries > 0 ORDER BY 1, 2" >"$work/days"
  [[ -s $work/diary ]] && cmp -s "$work/diary" "$work/days"
}
new_entries() { sql nutrition <<<"SELECT count(*), coalesce(sum((nutrients->>'energyKcal')::numeric), 0)::bigint FROM diary_entry WHERE tenant_id = '$tenant' AND name = 'Load'"; }
