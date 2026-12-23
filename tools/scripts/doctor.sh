#!/usr/bin/env bash
# Checks local tools against the versions pinned in tools/versions.env.
# Usage: doctor.sh [--profile repo,build,cluster,iac | all]   (default: all)
#
# Rule for each tool: it must be installed and be at least the pinned version.
# Tools with the "major" policy must also share the pin's major version, so a
# breaking upgrade is a deliberate change. Exit code 1 if any check fails.
set -euo pipefail

repo_root=$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)
versions_file=${VIVARA_VERSIONS_FILE:-$repo_root/tools/versions.env}
# shellcheck source=../versions.env
source "$versions_file"

profiles="all"
while [[ $# -gt 0 ]]; do
  case $1 in
    --profile) profiles=${2:?missing value for --profile}; shift 2 ;;
    -h | --help) sed -n '2,6p' "$0"; exit 0 ;;
    *) echo "unknown argument: $1" >&2; exit 2 ;;
  esac
done
[[ $profiles == all ]] && profiles="repo,build,cluster,iac"

# profile|policy|name|pinned version|version command|install hint
# policy: major (same major, at least the pin) or min (at least the pin)
checks=(
  "repo|min|git|$GIT_VERSION|git --version|https://git-scm.com/downloads"
  "repo|min|python3|$PYTHON_VERSION|python3 --version|sudo apt install python3 python3-venv"
  "repo|major|node|$NODE_VERSION|node --version|https://nodejs.org (or nvm install $NODE_VERSION)"
  "repo|major|task|$TASK_VERSION|task --version|tools/scripts/install-tools.sh"
  "repo|major|lefthook|$LEFTHOOK_VERSION|lefthook version|tools/scripts/install-tools.sh"
  "repo|major|bats|$BATS_VERSION|bats --version|tools/scripts/install-tools.sh"
  "repo|major|shellcheck|$SHELLCHECK_PY_VERSION|shellcheck --version|tools/scripts/install-tools.sh"
  "repo|major|actionlint|$ACTIONLINT_PY_VERSION|actionlint --version|tools/scripts/install-tools.sh"
  "repo|major|gitleaks|$GITLEAKS_VERSION|gitleaks version|tools/scripts/install-tools.sh"
  "repo|major|trivy|$TRIVY_VERSION|trivy --version|tools/scripts/install-tools.sh"
  "build|major|java|$JAVA_VERSION|java -version|sudo apt install openjdk-$JAVA_VERSION-jdk"
  "build|min|docker|$DOCKER_VERSION|docker version --format {{.Server.Version}}|https://docs.docker.com/engine/install/ubuntu/ (daemon must be running)"
  "cluster|major|k3d|$K3D_VERSION|k3d version|https://k3d.io"
  "cluster|major|kubectl|$KUBECTL_VERSION|kubectl version --client|https://kubernetes.io/docs/tasks/tools/"
  "cluster|major|helm|$HELM_VERSION|helm version --short|https://helm.sh/docs/intro/install/"
  "cluster|major|tilt|$TILT_VERSION|tilt version|https://docs.tilt.dev/install.html"
  "cluster|major|mkcert|$MKCERT_VERSION|mkcert -version|https://github.com/FiloSottile/mkcert#installation"
  "cluster|major|kubeconform|$KUBECONFORM_VERSION|kubeconform -v|tools/scripts/install-tools.sh cluster"
  "cluster|major|yq|$YQ_VERSION|yq --version|tools/scripts/install-tools.sh cluster"
  "cluster|major|promtool|$PROMETHEUS_VERSION|promtool --version|tools/scripts/install-tools.sh cluster"
  "iac|major|terraform|$TERRAFORM_VERSION|terraform version|tools/scripts/install-tools.sh iac"
  "iac|major|tflint|$TFLINT_VERSION|tflint --version|tools/scripts/install-tools.sh iac"
)

# First x.y or x.y.z in the text, at most three components.
extract_version() {
  grep -oE '[0-9]+\.[0-9]+(\.[0-9]+)?' <<<"$1" | head -n 1 || true
}

# True if $1 >= $2, comparing at most three numeric components.
version_ge() {
  local have want
  have=$(cut -d. -f1-3 <<<"$1")
  want=$(cut -d. -f1-3 <<<"$2")
  [[ $(printf '%s\n%s\n' "$want" "$have" | sort -V | head -n 1) == "$want" ]]
}

failures=0
printf '%-8s %-11s %-10s %-10s %s\n' PROFILE TOOL PINNED FOUND STATUS
for entry in "${checks[@]}"; do
  IFS='|' read -r profile policy name pinned cmd hint <<<"$entry"
  [[ ",$profiles," == *",$profile,"* ]] || continue

  binary=${cmd%% *}
  found="-"
  status="ok"
  if ! command -v "$binary" >/dev/null 2>&1; then
    status="MISSING  -> $hint"
  else
    # shellcheck disable=SC2086 # cmd is intentionally word-split
    # JVM tools print "Picked up JAVA_TOOL_OPTIONS ..." first; skip that noise.
    output=$($cmd 2>&1 | grep -v '^Picked up' || true)
    found=$(extract_version "$output")
    found=${found:-"?"}
    if [[ $found == "?" ]]; then
      status="UNKNOWN VERSION  -> $hint"
    elif [[ $policy == major && ${found%%.*} != "${pinned%%.*}" ]]; then
      status="WRONG MAJOR  -> want ${pinned%%.*}.x, $hint"
    elif ! version_ge "$found" "$pinned"; then
      status="TOO OLD  -> $hint"
    fi
  fi
  [[ $status == ok ]] || failures=$((failures + 1))
  printf '%-8s %-11s %-10s %-10s %s\n' "$profile" "$name" "$pinned" "$found" "$status"
done

if (( failures > 0 )); then
  echo "doctor: $failures check(s) failed" >&2
  exit 1
fi
echo "doctor: all checks passed"
