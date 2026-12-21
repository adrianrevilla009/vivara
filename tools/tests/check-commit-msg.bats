#!/usr/bin/env bats

setup() {
  script="$BATS_TEST_DIRNAME/../scripts/check-commit-msg.sh"
}

accept() { run "$script" --message "$1"; [ "$status" -eq 0 ]; }
reject() { run "$script" --message "$1"; [ "$status" -eq 1 ]; }

@test "accepts a type with a description" { accept "feat: add food search"; }
@test "accepts a scope" { accept "fix(booking): stop overbooking a slot"; }
@test "accepts several scopes" { accept "chore(platform-kernel,ci): bump versions"; }
@test "accepts a breaking-change marker" { accept "feat(api)!: drop v0 endpoints"; }
@test "accepts git merge and revert messages" {
  accept "Merge branch 'main' into feat/x"
  accept 'Revert "feat: add food search"'
  accept "fixup! feat: add food search"
}

@test "rejects an unknown type" { reject "feature: add food search"; }
@test "rejects a missing description" { reject "feat: "; }
@test "rejects a missing colon" { reject "feat add food search"; }
@test "rejects an upper-case scope" { reject "fix(Booking): stop overbooking"; }
@test "rejects a header over 100 characters" {
  reject "feat: $(printf 'a%.0s' {1..100})"
}

@test "reads the first non-comment line of a file" {
  file="$BATS_TEST_TMPDIR/msg"
  printf '# comment from git\ndocs: write the ADR template\n\nbody\n' >"$file"
  run "$script" "$file"
  [ "$status" -eq 0 ]
}

@test "explains the expected format on failure" {
  run "$script" --message "wip"
  [ "$status" -eq 1 ]
  [[ "$output" == *"Conventional Commits"* ]]
}

@test "fails with usage when called without arguments" {
  run "$script"
  [ "$status" -eq 2 ]
}
