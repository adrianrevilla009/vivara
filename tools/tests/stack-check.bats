#!/usr/bin/env bats
# stack.sh check and plan on fixture components (step 1.6). No cluster needed.

setup() {
  script="$BATS_TEST_DIRNAME/../scripts/stack.sh"
  deploy="$BATS_TEST_TMPDIR/deploy"
  mkdir -p "$deploy/components" "$deploy/profiles"
  export VIVARA_DEPLOY_DIR="$deploy"
  component gateway core
  component postgres core
  component keycloak core "[postgres, gateway]"
  component kafka optional "[postgres]"
  component connect optional "[kafka]"
  profile min "[gateway, postgres, keycloak]"
  profile dev "[gateway, postgres, keycloak, kafka, connect]"
}

# component <name> <layer> [needs]: a valid component with a Kustomize directory.
component() {
  local dir="$deploy/components/$1"
  mkdir -p "$dir/manifests"
  echo "resources: []" >"$dir/manifests/kustomization.yaml"
  cat >"$dir/component.yaml" <<YAML
name: $1
description: fixture $1
group: test
layer: $2
namespace: vivara-$1
needs: ${3:-[]}
memoryMi: 128
manifests: manifests
ready:
  - rollout: deployment/$1
YAML
}

profile() {
  printf 'name: %s\ndescription: fixture\ncomponents: %s\n' "$1" "$2" >"$deploy/profiles/$1.yaml"
}

set_field() { yq -i "$2" "$deploy/components/$1/component.yaml"; }

@test "a consistent set of components and profiles passes" {
  run "$script" check
  [ "$status" -eq 0 ]
  [[ $output == *"5 components, 2 profiles: ok"* ]]
}

@test "plan prints dependencies before the component" {
  run "$script" plan connect
  [ "$status" -eq 0 ]
  [ "$output" = "$(printf 'postgres\nkafka\nconnect')" ]
}

@test "plan prints each shared dependency once" {
  run "$script" plan keycloak
  [ "$output" = "$(printf 'postgres\ngateway\nkeycloak')" ]
}

@test "fails on a dependency that does not exist" {
  set_field kafka '.needs = ["zookeeper"]'
  run "$script" check
  [ "$status" -eq 1 ]
  [[ $output == *"kafka: needs unknown component zookeeper"* ]]
}

@test "fails on a dependency cycle" {
  set_field postgres '.needs = ["connect"]'
  run "$script" check
  [ "$status" -eq 1 ]
  [[ $output == *"dependency cycle"* ]]
}

@test "fails on an unknown layer" {
  set_field kafka '.layer = "sometimes"'
  run "$script" check
  [ "$status" -eq 1 ]
  [[ $output == *"kafka: layer must be core or optional"* ]]
}

@test "fails on an unknown field" {
  set_field kafka '.colour = "blue"'
  run "$script" check
  [ "$status" -eq 1 ]
  [[ $output == *"kafka: unknown field colour"* ]]
}

@test "fails when the name does not match the directory" {
  set_field kafka '.name = "kafka2"'
  run "$script" check
  [ "$status" -eq 1 ]
  [[ $output == *"kafka: name must match its directory"* ]]
}

@test "fails when memory is not a positive number of MiB" {
  set_field kafka '.memoryMi = "1Gi"'
  run "$script" check
  [ "$status" -eq 1 ]
  [[ $output == *"kafka: memoryMi must be a positive integer"* ]]
}

@test "fails on a Helm chart without a pinned version" {
  set_field kafka '.helm = {"chart": "oci://example.org/charts/kafka", "release": "kafka"}'
  run "$script" check
  [ "$status" -eq 1 ]
  [[ $output == *"kafka: helm.version must be an exact version"* ]]
}

@test "fails on a Helm chart with a version range" {
  set_field kafka '.helm = {"chart": "oci://example.org/charts/kafka", "version": "^1.2.0", "release": "kafka"}'
  run "$script" check
  [ "$status" -eq 1 ]
  [[ $output == *"kafka: helm.version must be an exact version"* ]]
}

@test "fails on a non-OCI Helm chart without a repository" {
  set_field kafka '.helm = {"chart": "kafka", "version": "1.2.0", "release": "kafka"}'
  run "$script" check
  [ "$status" -eq 1 ]
  [[ $output == *"kafka: helm.repo is required unless the chart is oci://"* ]]
}

@test "fails when neither a Helm chart nor a Kustomize directory is given" {
  set_field kafka 'del(.manifests)'
  run "$script" check
  [ "$status" -eq 1 ]
  [[ $output == *"kafka: needs helm, manifests or both"* ]]
}

@test "fails on a readiness check without rollout or resource and condition" {
  set_field kafka '.ready = [{"resource": "kafka/vivara"}]'
  run "$script" check
  [ "$status" -eq 1 ]
  [[ $output == *"kafka: each ready entry needs rollout, or resource and condition"* ]]
}

@test "fails on a prepare script that is missing or not executable" {
  set_field kafka '.prepare = "prepare.sh"'
  run "$script" check
  [ "$status" -eq 1 ]
  [[ $output == *"kafka: prepare script prepare.sh is missing or not executable"* ]]
  set_field kafka '.cleanup = "cleanup.sh"'
  run "$script" check
  [[ $output == *"kafka: cleanup script cleanup.sh is missing or not executable"* ]]
  set_field kafka 'del(.cleanup)'
  printf '#!/usr/bin/env bash\n' >"$deploy/components/kafka/prepare.sh"
  chmod +x "$deploy/components/kafka/prepare.sh"
  run "$script" check
  [ "$status" -eq 0 ]
}

@test "fails on a profile that names an unknown component" {
  profile dev "[gateway, postgres, keycloak, kafka, connect, redis]"
  run "$script" check
  [ "$status" -eq 1 ]
  [[ $output == *"profile dev: unknown component redis"* ]]
}

@test "fails on a profile that misses a declared dependency" {
  profile dev "[gateway, postgres, keycloak, connect]"
  run "$script" check
  [ "$status" -eq 1 ]
  [[ $output == *"profile dev: connect needs kafka, which is not in the profile"* ]]
}

@test "fails on a profile without every core component" {
  profile min "[gateway, postgres]"
  run "$script" check
  [ "$status" -eq 1 ]
  [[ $output == *"profile min: core component keycloak is missing"* ]]
}

@test "plan fails for an unknown component" {
  run "$script" plan redis
  [ "$status" -eq 1 ]
  [[ $output == *"unknown component redis"* ]]
}

@test "rejects an unknown command" {
  run "$script" frobnicate
  [ "$status" -eq 2 ]
}

@test "task gate runs the stack check over every profile" {
  root="$BATS_TEST_DIRNAME/../.."
  run task --taskfile "$root/Taskfile.yml" --dry gate
  [ "$status" -eq 0 ]
  [[ $output == *"tools/scripts/stack.sh check"* ]]
  for p in min dev full preview; do
    [[ $output == *"tools/scripts/stack.sh render $p"* ]] || return 1
  done
}

@test "render fails on a core kind with an unknown apiVersion" {
  cat >"$deploy/components/gateway/manifests/kustomization.yaml" <<'YAML'
resources: [deployment.yaml]
YAML
  printf 'apiVersion: apps/v1beta1\nkind: Deployment\nmetadata:\n  name: gateway\n' \
    >"$deploy/components/gateway/manifests/deployment.yaml"
  run "$script" render min "$BATS_TEST_TMPDIR/out"
  [ "$status" -eq 1 ]
  [[ $output == *"no schema for core kinds"*"Deployment apps/v1beta1"* ]]
}

@test "render only deletes rendered files in the output directory" {
  mkdir -p "$BATS_TEST_TMPDIR/out"
  touch "$BATS_TEST_TMPDIR/out/keep.txt"
  run "$script" render min "$BATS_TEST_TMPDIR/out"
  [ "$status" -eq 0 ]
  [ -f "$BATS_TEST_TMPDIR/out/keep.txt" ]
  [ -f "$BATS_TEST_TMPDIR/out/keycloak.yaml" ]
}
