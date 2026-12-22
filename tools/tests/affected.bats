#!/usr/bin/env bats
# Affected-module detection and the CI build selection (step 1.13).

setup() {
  # A git hook in a worktree exports these; the tests must not touch the real repository.
  unset GIT_DIR GIT_WORK_TREE GIT_INDEX_FILE
  root="$BATS_TEST_DIRNAME/../.."
  export VIVARA_ROOT_POM="$BATS_TEST_TMPDIR/pom.xml"
  cat >"$VIVARA_ROOT_POM" <<'P'
<project><modules>
  <module>libs/kernel</module>
  <module>libs/kernel-extra</module>
  <module>services/food/domain</module>
</modules></project>
P
  pom libs/kernel kernel
  pom libs/kernel-extra kernel-extra
  pom services/food/domain food-domain
}

# pom <module> <artifact> [dependency...]
pom() {
  local module_dir=$1
  mkdir -p "$BATS_TEST_TMPDIR/$module_dir"
  {
    printf '<parent>\n<artifactId>platform-parent</artifactId>\n</parent>\n<artifactId>%s</artifactId>\n' "$2"
    shift 2
    for dep in "$@"; do printf '<dependency><artifactId>%s</artifactId></dependency>\n' "$dep"; done
  } >"$BATS_TEST_TMPDIR/$module_dir/pom.xml"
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
    run affected docs/a.md "$path"
    [ "$output" = all ] || { echo "$path gave $output"; return 1; }
  done
}

@test "dependants are added, also through another module" {
  pom libs/kernel-extra kernel-extra kernel
  pom services/food/domain food-domain kernel-extra
  run affected libs/kernel/src/A.kt
  [ "$output" = "libs/kernel,libs/kernel-extra,services/food/domain" ]
  run affected services/food/domain/src/A.kt
  [ "$output" = "services/food/domain" ]
}

@test "a path no rule knows selects everything" {
  for path in libs/removed/src/A.kt contracts/openapi/food.yaml new-file; do
    run affected "$path"
    [ "$output" = all ] || { echo "$path gave $output"; return 1; }
  done
}

@test "documentation and deployment files select nothing" {
  run affected docs/plan/state.md libs/kernel/README.md deploy/components/kafka/component.yaml tests/e2e/journey.sh
  [ "$output" = none ]
}

@test "a move between modules selects both" {
  repo="$BATS_TEST_TMPDIR/repo"
  mkdir -p "$repo/tools/scripts" "$repo/libs/kernel" "$repo/libs/kernel-extra"
  cp "$root/tools/scripts/affected.sh" "$repo/tools/scripts/"
  cp "$BATS_TEST_TMPDIR/libs/kernel/pom.xml" "$repo/libs/kernel/"
  cp "$BATS_TEST_TMPDIR/libs/kernel-extra/pom.xml" "$repo/libs/kernel-extra/"
  git -C "$repo" init -q -b main
  g() { git -C "$repo" -c user.name=t -c user.email=t@example.invalid -c core.hooksPath=/dev/null "$@"; }
  echo content >"$repo/libs/kernel/A.kt"
  g add . && g commit -qm base
  g switch -qc change && g mv libs/kernel/A.kt libs/kernel-extra/Añ.kt && g commit -qm move
  run "$repo/tools/scripts/affected.sh" main
  [ "$output" = "libs/kernel,libs/kernel-extra" ]
}

@test "an unknown base ref fails instead of selecting nothing" {
  run "$root/tools/scripts/affected.sh" no-such-ref
  [ "$status" -ne 0 ]
}

@test "task build limits Maven to MODULES and their dependencies" {
  build() { task --taskfile "$root/Taskfile.yml" --dry build 2>&1; }
  MODULES=libs/kernel run build
  [[ $output == *"./mvnw -B -ntp verify -pl libs/kernel -am"* ]]
  MODULES=all run build
  [[ $output == *"./mvnw -B -ntp verify"* && $output != *"-pl"* ]]
  MODULES=none run build
  [[ $output != *"./mvnw"* ]]
}
