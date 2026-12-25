#!/usr/bin/env bats
# The preview in a codespace: one public address, its proxy and its start page (ADR 0021).

setup() {
  root=$(cd "$BATS_TEST_DIRNAME/../.." && pwd)
  script="$root/tools/scripts/preview.sh"
  export VIVARA_PUBLIC_URL=https://name-8080.app.github.dev
}

@test "in a codespace the addresses follow from its name" {
  run env -u VIVARA_PUBLIC_URL CODESPACE_NAME=happy-cat GITHUB_CODESPACES_PORT_FORWARDING_DOMAIN=app.github.dev "$script" links
  [ "$status" -eq 0 ]
  [[ $output == *"https://happy-cat-8080.app.github.dev/start"* ]]
  [[ $output == *"https://happy-cat-8025.app.github.dev/"* ]]
}

@test "without an address, or with a strange one, it does nothing" {
  run env -u VIVARA_PUBLIC_URL -u CODESPACE_NAME "$script" links
  [ "$status" -ne 0 ]
  VIVARA_PUBLIC_URL='https://x/#;rm' run "$script" links
  [ "$status" -ne 0 ]
  VIVARA_PUBLIC_URL='http://x.dev' run "$root/tools/scripts/stack.sh" check
  [ "$status" -ne 0 ]
}

@test "no manifest keeps a local address that a browser would need" {
  for dir in $(sed -n 's/^  - //p' "$root/deploy/profiles/preview.yaml"); do
    [ -d "$root/deploy/components/$dir/manifests" ] || continue
    kubectl kustomize "$root/deploy/components/$dir/manifests"
  done >"$BATS_TEST_TMPDIR/local.yaml"
  grep -q 'https://auth.vivara.localhost' "$BATS_TEST_TMPDIR/local.yaml"
  "$root/tools/scripts/stack.sh" render preview "$BATS_TEST_TMPDIR/out" >/dev/null
  run grep -rhoE '(https|wss)://[a-z]+\.vivara\.localhost' "$BATS_TEST_TMPDIR/out"
  [ -z "$output" ]
  grep -rq "issuer: $VIVARA_PUBLIC_URL/realms/vivara" "$BATS_TEST_TMPDIR/out"
}

@test "the forwarded ports stay private and only the front has an address" {
  config=$(grep -v '^ *//' "$root/.devcontainer/devcontainer.json")
  [ "$(jq -c .forwardPorts <<<"$config")" = "[8080,8025]" ]
  [ "$(jq -r .otherPortsAttributes.onAutoForward <<<"$config")" = ignore ]
  ! grep -qi public <<<"$(jq -c '[.portsAttributes, .otherPortsAttributes]' <<<"$config")"
  ! grep -E '^ *listen ' "$root/deploy/preview/nginx.conf" | grep -v '127.0.0.1:'
}
