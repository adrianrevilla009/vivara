#!/usr/bin/env bats
# Guards for the Terraform checks (step 1.15), with fake tools.

setup() {
  root="$BATS_TEST_DIRNAME/../.."
  export CALLS="$BATS_TEST_TMPDIR/calls" VIVARA_INFRA_DIR="$BATS_TEST_TMPDIR/infra"
  mkdir -p "$BATS_TEST_TMPDIR/bin" "$VIVARA_INFRA_DIR/envs/dev" "$VIVARA_INFRA_DIR/envs/prod"
  for tool in terraform tflint trivy; do
    printf '#!/usr/bin/env bash\necho "%s $*" >>"$CALLS"\n[[ "$*" != *"${FAIL:-nothing}"* ]]\n' "$tool" >"$BATS_TEST_TMPDIR/bin/$tool"
    chmod +x "$BATS_TEST_TMPDIR/bin/$tool"
  done
  PATH="$BATS_TEST_TMPDIR/bin:$PATH"
}

@test "every environment is initialised without a backend, validated and tested" {
  run "$root/tools/scripts/iac-check.sh"
  [ "$status" -eq 0 ]
  for env in dev prod; do
    grep -q "envs/$env/ init -backend=false .*-lockfile=readonly" "$CALLS"
    grep -q "envs/$env/ validate" "$CALLS"
    grep -q "envs/$env/ test" "$CALLS"
  done
}

@test "the checks never plan, apply or destroy" {
  "$root/tools/scripts/iac-check.sh"
  ! grep -qE '^terraform .*(plan|apply|destroy)' "$CALLS"
}

@test "a failure in any tool fails the check" {
  for part in "fmt -check" "--recursive" "config --quiet" "validate" " test"; do
    FAIL="$part" run "$root/tools/scripts/iac-check.sh"
    [ "$status" -ne 0 ] || { echo "ignored a failure of: $part"; return 1; }
  done
}

@test "no workflow holds Azure credentials or applies Terraform" {
  ! grep -rnEi 'ARM_CLIENT|AZURE_(CLIENT|CREDENTIALS|TENANT)|azure/login|terraform (plan|apply|destroy)' "$root/.github/workflows"
}

@test "every environment has a committed provider lock file" {
  for dir in "$root"/infra/envs/*/; do
    [ -f "$dir/.terraform.lock.hcl" ] || { echo "no lock file in $dir"; return 1; }
  done
}
