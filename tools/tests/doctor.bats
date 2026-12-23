#!/usr/bin/env bats
# Runs doctor.sh against fake tools so the result never depends on the host.

setup() {
  script="$BATS_TEST_DIRNAME/../scripts/doctor.sh"
  stubs="$BATS_TEST_TMPDIR/stubs"
  mkdir -p "$stubs"
  # Only basic utilities plus our stubs are on PATH.
  for util in bash grep sed sort head cut cat dirname env tr; do
    ln -s "$(command -v "$util")" "$stubs/$util"
  done
  versions="$BATS_TEST_TMPDIR/versions.env"
  cat >"$versions" <<'V'
GIT_VERSION=2.40.0
PYTHON_VERSION=3.12
NODE_VERSION=22
TASK_VERSION=3.55.0
LEFTHOOK_VERSION=2.3.3
BATS_VERSION=1.13.0
SHELLCHECK_PY_VERSION=0.12.0.1
ACTIONLINT_PY_VERSION=1.7.12.25
GITLEAKS_VERSION=8.30.1
JAVA_VERSION=21
DOCKER_VERSION=27.0.0
K3D_VERSION=5.9.0
KUBECTL_VERSION=1.38.0
HELM_VERSION=3.22.2
TILT_VERSION=0.38.0
MKCERT_VERSION=1.4.4
KUBECONFORM_VERSION=0.8.0
YQ_VERSION=4.55.1
PROMETHEUS_VERSION=3.17.0
TERRAFORM_VERSION=1.17.3
TFLINT_VERSION=0.66.0
TRIVY_VERSION=0.77.0
V
}

# stub <name> <output>: a fake tool that prints <output>.
stub() {
  printf '#!/usr/bin/env bash\ncat <<"OUT"\n%s\nOUT\n' "$2" >"$stubs/$1"
  chmod +x "$stubs/$1"
}

stub_repo_profile() {
  stub git "git version 2.43.0"
  stub python3 "Python 3.13.1"
  stub node "v22.12.0"
  stub task "3.55.0"
  stub lefthook "2.3.3"
  stub bats "Bats 1.13.0"
  stub trivy "Version: 0.77.0"
  stub shellcheck "ShellCheck - shell script analysis tool
version: 0.12.0"
  stub actionlint "1.7.12"
  stub gitleaks "8.30.1"
}

doctor() {
  PATH="$stubs" VIVARA_VERSIONS_FILE="$versions" run "$script" "$@"
}

@test "passes when every tool in the profile matches its pin" {
  stub_repo_profile
  doctor --profile repo
  [ "$status" -eq 0 ]
  [[ "$output" == *"all checks passed"* ]]
}

@test "reports a missing tool with an install hint" {
  stub_repo_profile
  rm "$stubs/gitleaks"
  doctor --profile repo
  [ "$status" -eq 1 ]
  [[ "$output" == *"gitleaks"*"MISSING"*"install-tools.sh"* ]]
}

@test "fails when a tool is older than its pin" {
  stub_repo_profile
  stub task "3.40.1"
  doctor --profile repo
  [ "$status" -eq 1 ]
  [[ "$output" == *"task"*"TOO OLD"* ]]
}

@test "fails on a different major version even if newer" {
  stub_repo_profile
  stub node "v24.1.0"
  doctor --profile repo
  [ "$status" -eq 1 ]
  [[ "$output" == *"node"*"WRONG MAJOR"* ]]
}

@test "accepts a newer major for minimum-policy tools such as docker" {
  stub java 'openjdk version "21.0.5"'
  stub docker "29.1.0"
  doctor --profile build
  [ "$status" -eq 0 ]
}

@test "ignores JAVA_TOOL_OPTIONS noise before the java version" {
  stub java 'Picked up JAVA_TOOL_OPTIONS: -Dhttps.proxyHost=127.0.0.1
openjdk version "21.0.5" 2024-10-15'
  stub docker "27.3.1"
  doctor --profile build
  [ "$status" -eq 0 ]
}

@test "flags a tool whose version cannot be read" {
  stub java 'openjdk version "21.0.5"'
  stub docker "Cannot connect to the Docker daemon"
  doctor --profile build
  [ "$status" -eq 1 ]
  [[ "$output" == *"docker"*"UNKNOWN VERSION"* ]]
}

@test "checks only the requested profiles" {
  stub_repo_profile
  doctor --profile repo
  [[ "$output" != *"k3d"* ]]
  [[ "$output" != *"terraform"* ]]
}

@test "checks every profile by default" {
  doctor
  [ "$status" -eq 1 ]
  [[ "$output" == *"k3d"* && "$output" == *"terraform"* && "$output" == *"java"* ]]
}

@test "checks the cluster tools, including kubeconform and yq" {
  stub k3d "k3d version v5.9.0"
  stub kubectl "Client Version: v1.38.0"
  stub helm "v3.22.2+g1234567"
  stub tilt "v0.38.0, built 2026-01-01"
  stub mkcert "v1.4.4"
  stub kubeconform "v0.8.0"
  stub yq "yq (https://github.com/mikefarah/yq/) version v4.55.1"
  stub promtool "promtool, version 3.17.0 (branch: HEAD, revision: 1234567)"
  doctor --profile cluster
  [ "$status" -eq 0 ]
  [[ "$output" == *"kubeconform"*"ok"* && "$output" == *"yq"*"ok"* && "$output" == *"promtool"*"ok"* ]]
}

@test "reports a missing yq with the cluster installer hint" {
  doctor --profile cluster
  [ "$status" -eq 1 ]
  [[ "$output" == *"yq"*"MISSING"*"install-tools.sh cluster"* ]]
}

@test "rejects unknown arguments" {
  doctor --frobnicate
  [ "$status" -eq 2 ]
}
