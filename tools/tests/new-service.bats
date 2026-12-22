#!/usr/bin/env bats
# new-service.sh (step 1.20). The generator workflow builds a generated service.

setup() {
  unset GIT_DIR GIT_WORK_TREE GIT_INDEX_FILE
  root="$BATS_TEST_DIRNAME/../.."
  export VIVARA_ROOT="$BATS_TEST_TMPDIR/repo"
  mkdir -p "$VIVARA_ROOT"
  (cd "$root" && git ls-files -coz --exclude-standard -- services contracts deploy pom.xml .gitignore |
    xargs -0 cp --parents -t "$VIVARA_ROOT")
  git -C "$VIVARA_ROOT" init -q
  script="$root/tools/scripts/new-service.sh"
}

@test "a generated service keeps nothing of the reference service" {
  "$script" food-catalog
  cd "$VIVARA_ROOT"
  for dir in services/food-catalog contracts/openapi/food-catalog contracts/events/food-catalog deploy/components/food-catalog; do
    [ -d "$dir" ] || { echo "missing $dir"; return 1; }
    run grep -rniw 'reference' "$dir"
    [ -z "$output" ] || { echo "$output"; return 1; }
    run find "$dir" -iname '*reference*'
    [ -z "$output" ] || { echo "$output"; return 1; }
  done
}

@test "packages have no dashes, everything else keeps the name" {
  "$script" food-catalog
  cd "$VIVARA_ROOT"
  main=services/food-catalog/bootstrap/src/main/kotlin/io/github/adrianrevilla009/vivara/foodcatalog/bootstrap/FoodCatalogApplication.kt
  grep -q '^package io.github.adrianrevilla009.vivara.foodcatalog.bootstrap$' "$main"
  grep -q 'class FoodCatalogApplication' "$main"
  grep -rq '"vivara.food-catalog.item.v1"' services/food-catalog/adapters-in
  grep -q '<artifactId>food-catalog-domain</artifactId>' services/food-catalog/domain/pom.xml
  [ -x deploy/components/food-catalog/prepare.sh ]
}

@test "modules and profiles are registered and the image starts at main" {
  "$script" food-catalog
  cd "$VIVARA_ROOT"
  [ "$(grep -c '<module>services/food-catalog/' pom.xml)" -eq 5 ]
  for profile in dev full; do
    yq -e '.components | contains(["food-catalog"])' "deploy/profiles/$profile.yaml"
  done
  [ "$(yq -o json -I 0 '.images[0]' deploy/components/food-catalog/manifests/kustomization.yaml)" = \
    '{"name":"food-catalog","newName":"ghcr.io/adrianrevilla009/vivara/food-catalog","newTag":"main"}' ]
  VIVARA_DEPLOY_DIR="$VIVARA_ROOT/deploy" "$root/tools/scripts/stack.sh" check
}

@test "bad, reserved and used names are refused and change nothing" {
  before=$(cd "$VIVARA_ROOT" && find . -type f | sort | md5sum)
  "$script" booking
  after=$(cd "$VIVARA_ROOT" && find . -type f | sort | md5sum)
  [ "$before" != "$after" ]
  for name in "" ab Booking food_catalog food--catalog -food reference platform-x "a b" object connect otel booking; do
    run "$script" "$name"
    [ "$status" -eq 2 ] || { echo "accepted '$name'"; return 1; }
  done
  [ "$after" = "$(cd "$VIVARA_ROOT" && find . -type f | sort | md5sum)" ]
}
