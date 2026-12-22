#!/usr/bin/env bats
# deploy-image.sh (step 1.19).

setup() {
  script="$BATS_TEST_DIRNAME/../scripts/deploy-image.sh"
  export VIVARA_DEPLOY_DIR="$BATS_TEST_TMPDIR/deploy"
  for c in billing billing-extra; do
    mkdir -p "$VIVARA_DEPLOY_DIR/components/$c/manifests"
    file="$VIVARA_DEPLOY_DIR/components/$c/manifests/kustomization.yaml"
    printf '# why\nresources: []\nimages:\n  - name: %s\n    newName: ghcr.io/x/%s\n    newTag: main\n' "$c" "$c" >"$file"
  done
  mkdir -p "$VIVARA_DEPLOY_DIR/components/plain/manifests"
  echo 'resources: []' >"$VIVARA_DEPLOY_DIR/components/plain/manifests/kustomization.yaml"
  file="$VIVARA_DEPLOY_DIR/components/billing/manifests/kustomization.yaml"
  digest="sha256:$(printf 'a%.0s' {1..64})"
}

@test "a digest replaces the tag of that image only, and comments stay" {
  run "$script" billing "ghcr.io/x/billing@$digest"
  [ "$status" -eq 0 ]
  [ "$output" = "$file" ]
  [ "$(yq -o json -I 0 '.images' "$file")" = '[{"name":"billing","newName":"ghcr.io/x/billing","digest":"'"$digest"'"}]' ]
  grep -q '^# why' "$file"
  grep -q 'newTag: main' "$VIVARA_DEPLOY_DIR/components/billing-extra/manifests/kustomization.yaml"
}

@test "a tag replaces a digest" {
  "$script" billing "ghcr.io/x/billing@$digest"
  "$script" billing vivara.local:5000/billing:e2e
  [ "$(yq '.images[0].newName + " " + .images[0].newTag' "$file")" = "vivara.local:5000/billing e2e" ]
  [ "$(yq '.images[0].digest' "$file")" = null ]
}

@test "an image nothing deploys changes nothing" {
  run "$script" image-probe "ghcr.io/x/image-probe@$digest"
  [ "$status" -eq 0 ]
  [ -z "$output" ]
}

@test "a malformed reference is refused" {
  for ref in ghcr.io/x/billing "ghcr.io/x/billing@sha256:abc"; do
    run "$script" billing "$ref"
    [ "$status" -eq 2 ]
  done
}
