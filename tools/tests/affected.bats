#!/usr/bin/env bats
# Affected-module detection and the CI build selection (step 1.13).

setup() {
  root="$BATS_TEST_DIRNAME/../.."
  export VIVARA_ROOT_POM="$BATS_TEST_TMPDIR/pom.xml"
  cat >"$VIVARA_ROOT_POM" <<'P'
<project><modules>
  <module>libs/kernel</module>
  <module>libs/kernel-extra</module>
  <module>services/food/domain</module>
</modules></project>
P
}

affected() { printf '%s\n' "$@" | "$root/tools/scripts/affected.sh" --stdin; }

@test "a change inside modules prints those modules once, sorted" {
  run affected services/food/domain/pom.xml libs/kernel/src/A.kt libs/kernel/src/B.kt
  [ "$output" = "libs/kernel,services/food/domain" ]
}

@test "a module whose name is a prefix of another is not confused with it" {
  run affected libs/kernel-extra/src/A.kt
  [ "$output" = "libs/kernel-extra" ]
}

@test "shared inputs select everything" {
  for path in pom.xml parent/platform-bom/pom.xml .mvn/wrapper/maven-wrapper.properties \
    config/detekt.yml tools/versions.env Taskfile.yml .github/workflows/pr-check.yml; do
    run affected docs/a.txt "$path"
    [ "$output" = all ] || { echo "$path gave $output"; return 1; }
  done
}

@test "a path under libs or services outside every module selects everything" {
  run affected libs/removed/src/A.kt
  [ "$output" = all ]
}

@test "documentation and deployment files select nothing" {
  run affected docs/plan/state.md libs/kernel/README.md deploy/components/kafka/component.yaml
  [ "$output" = none ]
}

@test "a move between modules selects both" {
  repo="$BATS_TEST_TMPDIR/repo"
  mkdir -p "$repo/tools/scripts" "$repo/libs/kernel" "$repo/libs/kernel-extra"
  cp "$root/tools/scripts/affected.sh" "$repo/tools/scripts/"
  git -C "$repo" init -q -b main
  g() { git -C "$repo" -c user.name=t -c user.email=t@example.invalid -c core.hooksPath=/dev/null "$@"; }
  echo content >"$repo/libs/kernel/A.kt"
  g add . && g commit -qm base
  g switch -qc change && g mv libs/kernel/A.kt libs/kernel-extra/A.kt && g commit -qm move
  run "$repo/tools/scripts/affected.sh" main
  [ "$output" = "libs/kernel,libs/kernel-extra" ]
}

@test "an unknown base ref fails instead of selecting nothing" {
  run "$root/tools/scripts/affected.sh" no-such-ref
  [ "$status" -ne 0 ]
}

@test "task build limits Maven to MODULES, with dependencies and dependants" {
  build() { task --taskfile "$root/Taskfile.yml" --dry build 2>&1; }
  MODULES=libs/kernel run build
  [[ $output == *"./mvnw -B -ntp verify -pl libs/kernel -am -amd"* ]]
  MODULES=all run build
  [[ $output == *"./mvnw -B -ntp verify"* && $output != *"-pl"* ]]
  MODULES=none run build
  [[ $output != *"./mvnw"* ]]
}
