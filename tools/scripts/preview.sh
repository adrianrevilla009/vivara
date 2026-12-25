#!/usr/bin/env bash
# Runs the app in a GitHub Codespace, to try it from any browser (docs/runbooks/preview.md, ADR 0021).
#   preview.sh up      start what is missing; run again after a pause or an error
#   preview.sh links   print the addresses
#   preview.sh passwords   of the demo and the operator account
#   preview.sh status  memory, disk, what is on and what does not run
#   preview.sh page <state> [text]   write the start page (state: starting, ready or failed)
#
# Everything listens on the loopback interface. Codespaces forwards port 8080 (app, sign-in, start page)
# and 8025 (mails) to addresses that only the owner of the codespace can open.
# Elsewhere: VIVARA_PUBLIC_URL=https://<host> names the address that leads to port 8080. Nothing promises that this
# one is private, so the start page then shows no password.
# Needs: docker, curl, jq, openssl; installs the pinned cluster tools itself.
set -euo pipefail

repo_root=$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)
cd "$repo_root"
# shellcheck source=../versions.env
source tools/versions.env
export PATH="${VIVARA_TOOLS_DIR:-$HOME/.local/share/vivara-tools}/bin:$PATH"

out=.cache/preview
profile=preview
components=$(sed -n 's/^  - //p' "deploy/profiles/$profile.yaml")

die() { echo "preview: $*" >&2; exit 1; }

# address <port>: where the browser reaches it.
address() { echo "https://$CODESPACE_NAME-$1.${GITHUB_CODESPACES_PORT_FORWARDING_DOMAIN:-app.github.dev}"; }
if [[ -n ${CODESPACE_NAME:-} ]]; then
  VIVARA_PUBLIC_URL=$(address 8080)
  mail_url=$(address 8025)
else
  mail_url=${VIVARA_MAIL_URL:-http://localhost:8025}
fi
[[ ${VIVARA_PUBLIC_URL:-} =~ ^https://[a-z0-9.-]+$ ]] || die "not in a codespace: set VIVARA_PUBLIC_URL=https://<host>"
export VIVARA_PUBLIC_URL

# password <secret>: of an account that Keycloak made; empty while there is none.
password() {
  kubectl --context k3d-vivara -n vivara-keycloak get secret "$1" -o jsonpath='{.data.password}' 2>/dev/null |
    base64 -d || true
}

# page <state> [text]: the start page. Without scripts, it asks for itself again until all is ready.
page() {
  local state=$1 text=${2:-} title refresh="" body secret="<code>tools/scripts/preview.sh passwords</code> in the terminal prints it"
  [[ -z ${CODESPACE_NAME:-} ]] || secret="<code>$(password keycloak-demo)</code>"
  mkdir -p "$out/www"
  case $state in
    ready)
      title="Vivara is ready"
      body="<p><a class=button href=\"/\">Open Vivara</a></p>
<h2>Demo account</h2><p>Runs the centre <em>Vivara Demo</em>.<br>User <code>demo@vivara.localhost</code><br>Password $secret</p>
<h2>Operator account</h2><p>Creates centres.<br><a href=\"/root\">Operator pages</a><br>User <code>operator</code><br>Password: type <code>tools/scripts/preview.sh passwords</code> in the terminal of the editor</p>
<h2>Mails</h2><p>Nothing leaves this machine. <a href=\"$mail_url/\">Read what Vivara sent</a></p>
<p class=note>Stop the codespace at <a href=\"https://github.com/codespaces\">github.com/codespaces</a> when you are done: only running time counts against the free hours.</p>"
      ;;
    failed)
      title="Vivara did not start"
      body="<p>$text</p><p>Stop the codespace at <a href=\"https://github.com/codespaces\">github.com/codespaces</a> and open it again: it goes on from where it stopped.</p>"
      ;;
    *)
      title="Vivara is starting"
      refresh='<meta http-equiv="refresh" content="10">'
      body="<p>$text</p><p>The first start takes a while, later ones are shorter. This page updates itself.</p>"
      ;;
  esac
  cat >"$out/www/start.html.new" <<HTML
<!doctype html>
<html lang="en"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width, initial-scale=1">
$refresh<title>$title</title>
<style>
:root { color-scheme: light dark }
body { font: 1.1rem/1.6 system-ui, sans-serif; max-width: 34rem; margin: 0 auto; padding: 2rem 1.25rem }
h1 { font-size: 1.7rem; line-height: 1.2 } h2 { font-size: 1.1rem; margin: 2rem 0 .25rem } p { margin: .5rem 0 }
code { font-size: 1.05em; overflow-wrap: anywhere; user-select: all }
.button { display: inline-block; padding: .8rem 1.4rem; border-radius: .6rem; background: #1f5f5b; color: #fff; text-decoration: none }
.note { margin-top: 2rem }
</style></head>
<body><h1>$title</h1>
$body
</body></html>
HTML
  # A new file under the old name: nobody ever reads half a page.
  mv "$out/www/start.html.new" "$out/www/start.html"
}

passwords() {
  echo "demo@vivara.localhost  $(password keycloak-demo)"
  echo "operator               $(password keycloak-operator)"
}

links() {
  echo
  echo "  Vivara:      $VIVARA_PUBLIC_URL/start"
  echo "  Its mails:   $mail_url/"
  echo
}

# The proxy in front, with the image the web app uses.
front() {
  local image
  image=$(sed -n 's/^FROM //p' web/Dockerfile | tail -n 1)
  sed "s#@PUBLIC_URL@#$VIVARA_PUBLIC_URL#g" deploy/preview/nginx.conf >"$out/nginx.conf"
  docker rm --force vivara-preview >/dev/null 2>&1 || true
  # The host's network: it reaches the gateway on 127.0.0.1 and listens nowhere else.
  docker run --detach --name vivara-preview --network host --read-only --tmpfs /tmp --cap-drop ALL \
    --security-opt no-new-privileges \
    --volume "$repo_root/$out/nginx.conf:/etc/nginx/nginx.conf:ro" \
    --volume "$repo_root/$out/www:/srv/preview:ro" "$image" >/dev/null
  curl -fsS --retry 10 --retry-delay 1 --retry-connrefused --output /dev/null http://localhost:8080/start
}

cluster() {
  local args=() more=()
  # A pause while it was being made leaves half a cluster, without anything in it yet.
  [[ ! -e $out/creating ]] || k3d cluster delete vivara
  if ! k3d cluster list vivara >/dev/null 2>&1; then
    # We do not choose the host's kernel settings, and the kubelet refuses cgroup v1 unless told otherwise.
    if [[ $(stat -fc %T /sys/fs/cgroup) != cgroup2fs ]]; then
      args+=(--volume "$repo_root/deploy/preview/kubelet.yaml:/var/lib/rancher/k3s/agent/etc/kubelet.conf.d/90-vivara.conf@server:*")
    fi
    touch "$out/creating"
    # For tests: such as the caches of a machine without a direct way out.
    read -ra more <<<"${VIVARA_K3D_ARGS:-}"
    k3d cluster create --config deploy/local/k3d.yaml --image "rancher/k3s:$K3S_VERSION" "${args[@]}" "${more[@]}"
    rm "$out/creating"
  else
    k3d cluster start vivara --wait
    k3d kubeconfig merge vivara --kubeconfig-merge-default --kubeconfig-switch-context=false >/dev/null
  fi
}

# Pods that should run and are not ready, a line for each.
waiting() {
  kubectl --context k3d-vivara get pods -A -o json | jq -r '.items[]
    # A failed one, such as after too little memory, stays in the list next to the one that took its place.
    | select(.status.phase != "Succeeded" and .status.phase != "Failed" and ([.status.containerStatuses[]?.ready] | (length > 0 and all) | not))
    | "  \(.metadata.namespace) \(.metadata.name) \(.status.phase)"'
}

# everything_runs <seconds>: until no pod is missing. After a pause all start at once, some of them again, and
# for a moment the cluster still tells how it was before: so twice in a row.
everything_runs() {
  local give_up=$((SECONDS + $1)) left good=0
  while ((good < 2)); do
    left=$(waiting) || left="  the cluster does not answer"
    if [[ -z $left ]]; then
      good=$((good + 1))
    else
      good=0
      ((SECONDS < give_up)) || { echo "$left" >&2; return 1; }
      page starting "Waiting until everything answers ($(wc -l <<<"$left") to go)"
    fi
    sleep 5
  done
}

# Tells how far it is while the stack switches things on.
progress() {
  local line name done=0 total
  total=$(wc -w <<<"$components")
  while IFS= read -r line; do
    echo "$line"
    [[ $line == "==> on: "* ]] || continue
    done=$((done + 1))
    name=${line#"==> on: "}
    page starting "Part $done of $total: ${name%% *}"
  done
}

up() {
  local tool
  for tool in docker curl jq openssl; do command -v "$tool" >/dev/null || die "$tool is missing"; done
  trap 'page failed "It stopped on the way. The terminal says why."; links' EXIT
  page starting "Preparing the machine"
  # Docker starts together with the codespace and may need a moment.
  timeout 120 bash -c 'until docker info >/dev/null 2>&1; do sleep 2; done'
  front
  links
  # promtool is the last one that the script installs.
  command -v promtool >/dev/null || tools/scripts/install-tools.sh cluster
  page starting "Starting the cluster"
  cluster
  # After a pause: what is there comes first, because new parts need it.
  everything_runs 900
  tools/scripts/stack.sh profile "$profile" 2>&1 | progress
  everything_runs 900
  page starting "Opening the demo centre"
  deploy/preview/demo-centre.sh
  page ready
  trap - EXIT
  echo "Vivara is ready."
  links
}

status() {
  free -m
  df -h /var/lib/docker
  docker logs --tail 20 vivara-preview
  tools/scripts/stack.sh status
  echo "Pods that do not run:"
  waiting
  echo "Last warnings:"
  kubectl --context k3d-vivara get events -A --field-selector type=Warning --sort-by=.lastTimestamp | tail -n 15
}

case ${1:-} in
  up) up ;;
  status) status ;;
  links) links ;;
  passwords) passwords ;;
  page) page "${2:?state}" "${3:-}" ;;
  *) sed -n '2,7p' "$0" >&2; exit 2 ;;
esac
