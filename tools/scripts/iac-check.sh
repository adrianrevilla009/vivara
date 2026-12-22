#!/usr/bin/env bash
# Checks everything under infra/ without credentials: format, validate, tflint,
# Trivy and tests against mocked providers. It never plans or applies.
# Usage: iac-check.sh [graph-dir]   writes one dependency graph per environment
set -euo pipefail

repo_root=$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)
infra=${VIVARA_INFRA_DIR:-$repo_root/infra}
graphs=${1:-}
[[ -z $graphs ]] || { mkdir -p "$graphs"; graphs=$(cd "$graphs" && pwd); }
export TF_IN_AUTOMATION=1 CHECKPOINT_DISABLE=1

echo "==> format"
terraform fmt -check -diff -recursive "$infra"

echo "==> tflint"
tflint --init --config "$infra/.tflint.hcl"
tflint --chdir "$infra" --recursive --config "$infra/.tflint.hcl"

echo "==> trivy"
trivy config --quiet --skip-version-check --severity HIGH,CRITICAL --exit-code 1 "$infra"

for dir in "$infra"/envs/*/; do
  env=$(basename "$dir")
  echo "==> $env: init, validate, test"
  terraform -chdir="$dir" init -backend=false -input=false -lockfile=readonly >/dev/null
  terraform -chdir="$dir" validate
  terraform -chdir="$dir" test
  [[ -z $graphs ]] || terraform -chdir="$dir" graph >"$graphs/$env.dot"
done
