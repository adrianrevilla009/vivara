#!/bin/sh
# Moves files between $work and the object store. Runs in the image of curl, which can sign requests for S3.
#   store.sh put             stores every file, removes those older than 14 days, and tells when it was done
#   store.sh get [seconds]   the newest whole copy, and the changes since; with a time (seconds since 1970) of that time
set -eu
work=${work:-/work}
bucket=$STORE_URL/backups
umask 077
printf 'user = "%s:%s"\naws-sigv4 = "aws:amz:us-east-1:s3"\n' "$STORE_ID" "$STORE_KEY" >/tmp/access
# The network lets a new pod out only after some seconds, and refuses it until then.
s3() { curl -sS --fail-with-body --retry 8 --retry-connrefused --retry-max-time 120 --max-time 600 -K /tmp/access "$@"; }
stamp() { date -u -d "@$1" +%Y%m%dT%H%M%SZ; }
before() { awk 'BEGIN { exit !(ARGV[1] "" < ARGV[2] "") }' "$1" "$2"; }
# list <prefix> [after]: up to a thousand names, oldest first
list() {
  answer=$(s3 "$bucket?list-type=2&prefix=mongodb/$1${2:+&start-after=mongodb/$2}") || return 1
  printf '%s\n' "$answer" | tr '<' '\n' | sed -n 's/^Key>mongodb\///p'
}

put() {
  for file in "$work"/*.gz; do
    name=${file##*/}
    s3 -T "$file" -H 'Content-Type: application/gzip' "$bucket/mongodb/$name"
    echo "stored $name, $(wc -c <"$file") bytes"
  done
  old=$(stamp $(($(date +%s) - 14 * 86400)))
  for kind in full log; do
    list "$kind-" | while read -r it; do
      before "$it" "$kind-$old" || break
      s3 -X DELETE "$bucket/mongodb/$it"
    done
  done
  # The metric vivara_backup_finished_seconds: how new the newest of each kind is. Without a collector they are still there.
  point() {
    newest='' # there are more files of the log than one list holds
    while more=$(list "$1-" "$newest" | tail -n 1) && [ -n "$more" ]; do newest=$more; done
    [ -n "$newest" ] || return 0
    newest=${newest#"$1-"}
    printf '{"timeUnixNano": "%s000000000", "asDouble": %s, "attributes": [{"key": "kind", "value": {"stringValue": "%s"}}]}' \
      "$(date +%s)" "$(date -u -D %Y%m%dT%H%M%SZ -d "${newest%.gz}" +%s)" "$1"
  }
  full=$(point full) log=$(point log)
  curl -sS --max-time 10 -H 'Content-Type: application/json' "$OTEL_URL/v1/metrics" -d @- <<JSON || true
{"resourceMetrics": [{"resource": {"attributes": [{"key": "service.name", "value": {"stringValue": "backup"}}]},
  "scopeMetrics": [{"metrics": [{"name": "vivara.backup.finished", "unit": "s", "gauge": {"dataPoints": [
    $full${full:+${log:+,}}$log]}}]}]}]}
JSON
}

get() {
  until=${1:-$(date +%s)}
  end=$(stamp "$until")
  all=$(list full-)
  full=$(for it in $all; do before "full-$end.gz" "$it" || echo "$it"; done | tail -n 1)
  [ -n "$full" ] || { echo "there is no copy from before $end" >&2; exit 1; }
  echo "$full"
  s3 -o "$work/$full" "$bucket/mongodb/$full"
  after=log-${full#full-}
  # The first file that is newer than the time still has changes from before it.
  while :; do
    names=$(list log- "$after")
    [ -n "$names" ] || break
    for it in $names; do
      echo "$it"
      s3 -o "$work/$it" "$bucket/mongodb/$it"
      after=$it
      if before "log-$end" "$it"; then return; fi
    done
  done
}

case ${1:-} in
  put) put ;;
  get) get "${2:-}" ;;
  *) sed -n '2,5p' "$0" >&2; exit 2 ;;
esac
