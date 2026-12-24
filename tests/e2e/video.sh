#!/usr/bin/env bash
# A client and a professional meet on video: appointments, their messages, a room that only the
# two can enter, and notes that keep their readers (phase 7 exit gate).
# Usage: video.sh     needs the web app, tenant, identity, notification, video-sessions and livekit
set -euo pipefail
# shellcheck source=lib.sh
source "$(dirname "${BASH_SOURCE[0]}")/lib.sh"

say "two browsers in one session"
head -c 24 /dev/urandom | base64 | tr -d '/+=\n' >"$work/password"
(cd "$(dirname "${BASH_SOURCE[0]}")/../../web" &&
  OPERATOR_PASSWORD=$(password_of operator) PERSON_PASSWORD=$(cat "$work/password") \
    npx playwright test video --config playwright.cluster.config.ts --trace off)

say "nobody makes rooms or joins from outside"
answer=$(http -o /dev/null -w '%{http_code}' "$app/api/video-sessions/v1/appointments")
[[ $answer == 401 ]] || fail "appointments answered $answer without a token"
answer=$(http -o /dev/null -w '%{http_code}' "$app/livekit/rtc/validate?access_token=x")
[[ $answer == 401 ]] || fail "LiveKit answered $answer to a wrong ticket"
answer=$(http -o /dev/null -w '%{http_code}' -X POST -H 'Content-Type: application/json' -d '{}' \
  "$app/livekit/twirp/livekit.RoomService/ListRooms")
# The web app answers: it takes no POST.
[[ $answer == 405 ]] || fail "the room service answered $answer from outside"
