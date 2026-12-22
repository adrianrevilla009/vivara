#!/usr/bin/env bats
# stack.sh up, down, status and profile against fake kubectl and helm (step 1.7).
# The fakes log every call and keep "on" records as files.

setup() {
  script="$BATS_TEST_DIRNAME/../scripts/stack.sh"
  deploy="$BATS_TEST_TMPDIR/deploy"
  state="$BATS_TEST_TMPDIR/state"
  log="$BATS_TEST_TMPDIR/calls.log"
  stubs="$BATS_TEST_TMPDIR/stubs"
  mkdir -p "$deploy/components" "$deploy/profiles" "$state" "$stubs"
  export VIVARA_DEPLOY_DIR="$deploy" STACK_STATE="$state" STACK_LOG="$log"
  export PATH="$stubs:$PATH" STACK_RETRY_DELAY=0
  : >"$log"
  fake_kubectl
  fake_helm
  component gateway core
  component postgres core
  component keycloak core "[postgres, gateway]"
  component kafka optional "[postgres]"
  component connect optional "[kafka]"
  profile min "[gateway, postgres, keycloak]"
  profile dev "[gateway, postgres, keycloak, kafka, connect]"
}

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

fake_kubectl() {
  cat >"$stubs/kubectl" <<'SH'
#!/usr/bin/env bash
echo "kubectl $*" >>"$STACK_LOG"
args=" $* "
name_after() { local prev=""; for a in "$@"; do [[ $prev == "$1" ]] && { echo "$a"; return; }; prev=$a; done; }
case $args in
  *" config get-contexts "*) [[ -z ${NO_CONTEXT:-} ]] ;;
  *" get configmaps -l vivara.io/stack=component "*)
    for f in "$STACK_STATE"/*; do [[ -e $f ]] && echo "configmap/component-${f##*/}"; done ;;
  *" get configmap component-"*)
    n=${args#* get configmap component-}; [[ -e $STACK_STATE/${n%% *} ]] ;;
  *" create configmap component-"*)
    n=${args#* create configmap component-}; touch "$STACK_STATE/${n%% *}" ;;
  *" delete configmap component-"*)
    n=${args#* delete configmap component-}; rm -f "$STACK_STATE/${n%% *}" ;;
  *" top pods "*) echo "pod-a 1m 100Mi"; echo "pod-b 1m 28Mi" ;;
  *) exit 0 ;;
esac
SH
  chmod +x "$stubs/kubectl"
}

fake_helm() {
  printf '#!/usr/bin/env bash\necho "helm $*" >>"$STACK_LOG"\n[[ $3 == status && -n ${NO_RELEASE:-} ]] && exit 1\nexit 0\n' >"$stubs/helm"
  chmod +x "$stubs/helm"
}

on() { touch "$state/$1"; }
line_of() { grep -n -- "$1" "$log" | head -n 1 | cut -d: -f1; }

@test "up installs dependencies first, waits for each and records it as on" {
  run "$script" up keycloak
  [ "$status" -eq 0 ]
  [ -e "$state/postgres" ] && [ -e "$state/gateway" ] && [ -e "$state/keycloak" ]
  [ "$(line_of "apply -k $deploy/components/postgres")" -lt "$(line_of "apply -k $deploy/components/keycloak")" ]
  grep -q "rollout status deployment/keycloak" "$log"
}

@test "up skips components that are already on" {
  on postgres
  run "$script" up kafka
  [ "$status" -eq 0 ]
  ! grep -q "apply -k $deploy/components/postgres" "$log"
  grep -q "apply -k $deploy/components/kafka" "$log"
}

@test "up installs a Helm chart before its Kustomize directory" {
  yq -i '.helm = {"chart": "oci://example.org/charts/kafka", "version": "1.2.3", "release": "kafka"}' \
    "$deploy/components/kafka/component.yaml"
  on postgres
  run "$script" up kafka
  [ "$status" -eq 0 ]
  grep -q "helm --kube-context k3d-vivara upgrade --install kafka oci://example.org/charts/kafka --version 1.2.3 --namespace vivara-kafka" "$log"
  [ "$(line_of "upgrade --install kafka")" -lt "$(line_of "apply -k $deploy/components/kafka")" ]
}

@test "up runs the prepare script in the namespace before the chart" {
  yq -i '.prepare = "prepare.sh" | .helm = {"chart": "oci://example.org/charts/kafka", "version": "1.2.3", "release": "kafka"}' \
    "$deploy/components/kafka/component.yaml"
  printf '#!/usr/bin/env bash\necho "prepare $STACK_CONTEXT $STACK_NAMESPACE" >>"$STACK_LOG"\n' \
    >"$deploy/components/kafka/prepare.sh"
  chmod +x "$deploy/components/kafka/prepare.sh"
  on postgres
  run "$script" up kafka
  [ "$status" -eq 0 ]
  grep -q "prepare k3d-vivara vivara-kafka" "$log"
  [ "$(line_of "label namespace vivara-kafka")" -lt "$(line_of "prepare k3d-vivara")" ]
  [ "$(line_of "prepare k3d-vivara")" -lt "$(line_of "upgrade --install kafka")" ]
}

@test "up lets Helm take ownership of existing objects when the component asks" {
  yq -i '.helm = {"chart": "oci://example.org/charts/kafka", "version": "1.2.3", "release": "kafka", "takeOwnership": true}' \
    "$deploy/components/kafka/component.yaml"
  on postgres
  run "$script" up kafka
  [ "$status" -eq 0 ]
  grep -q "upgrade --install kafka .* --take-ownership" "$log"
}

@test "a first install with takeOwnership uses helm install, which honours the flag" {
  yq -i '.helm = {"chart": "oci://example.org/charts/kafka", "version": "1.2.3", "release": "kafka", "takeOwnership": true}' \
    "$deploy/components/kafka/component.yaml"
  on postgres
  NO_RELEASE=1 run "$script" up kafka
  [ "$status" -eq 0 ]
  grep -q "helm --kube-context k3d-vivara install kafka .* --take-ownership" "$log"
  ! grep -q "upgrade --install kafka" "$log"
}

@test "up waits for a resource condition" {
  yq -i '.ready = [{"resource": "kafka/vivara", "condition": "Ready"}]' "$deploy/components/kafka/component.yaml"
  on postgres
  run "$script" up kafka
  [ "$status" -eq 0 ]
  grep -q "wait --for=condition=Ready kafka/vivara" "$log"
}

@test "up runs the after script once the component is ready, with the components directory" {
  yq -i '.after = "after.sh"' "$deploy/components/kafka/component.yaml"
  printf '#!/usr/bin/env bash\necho "after $STACK_NAMESPACE $STACK_COMPONENTS_DIR" >>"$STACK_LOG"\n' \
    >"$deploy/components/kafka/after.sh"
  chmod +x "$deploy/components/kafka/after.sh"
  on postgres
  run "$script" up kafka
  [ "$status" -eq 0 ]
  grep -q "after vivara-kafka $deploy/components" "$log"
  [ "$(line_of "rollout status deployment/kafka")" -lt "$(line_of "after vivara-kafka")" ]
}

@test "argo-cd apps.sh creates a manual-sync application for every real component" {
  root="$BATS_TEST_DIRNAME/../.."
  printf '#!/usr/bin/env bash\ncat "${@: -1}" >"$STACK_LOG.apps"\n' >"$stubs/kubectl"
  chmod +x "$stubs/kubectl"
  STACK_CONTEXT=k3d-vivara STACK_NAMESPACE=vivara-argocd STACK_COMPONENTS_DIR="$root/deploy/components" \
    run "$root/deploy/components/argo-cd/apps.sh"
  [ "$status" -eq 0 ]
  apps="$log.apps"
  [ "$(yq -N 'select(.kind == "Application") | .metadata.name' "$apps" | wc -l)" -eq "$(ls "$root/deploy/components" | wc -l)" ]
  [ "$(yq -N 'select(.metadata.name == "kyverno") | .spec.sources[0].repoURL' "$apps")" = "oci://ghcr.io/kyverno/charts/kyverno" ]
  [ "$(yq -N 'select(.metadata.name == "kyverno") | .spec.sources[0].helm.valueFiles[0]' "$apps")" = '$values/deploy/components/kyverno/values.yaml' ]
  [ "$(yq -N 'select(.metadata.name == "mailpit") | .spec.sources[0].path' "$apps")" = "deploy/components/mailpit/manifests" ]
  [ "$(yq -N '[select(.spec.syncPolicy != null)] | length' "$apps" | sort -u)" = "0" ]
}

@test "down refuses while an on component needs it" {
  on postgres; on kafka; on connect
  run "$script" down kafka
  [ "$status" -eq 1 ]
  [[ $output == *"connect needs kafka"* ]]
  [ -e "$state/kafka" ]
}

@test "down runs the cleanup script before uninstalling" {
  yq -i '.cleanup = "cleanup.sh" | .helm = {"chart": "oci://example.org/charts/kafka", "version": "1.2.3", "release": "kafka"}' \
    "$deploy/components/kafka/component.yaml"
  printf '#!/usr/bin/env bash\necho "cleanup $STACK_NAMESPACE" >>"$STACK_LOG"\n' >"$deploy/components/kafka/cleanup.sh"
  chmod +x "$deploy/components/kafka/cleanup.sh"
  on postgres; on kafka
  run "$script" down kafka
  [ "$status" -eq 0 ]
  [ "$(line_of "cleanup vivara-kafka")" -lt "$(line_of "helm --kube-context k3d-vivara uninstall kafka")" ]
}

@test "down refuses a core component without --force" {
  on gateway
  run "$script" down gateway
  [ "$status" -eq 1 ]
  [[ $output == *"gateway is a core component"* ]]
  [ -e "$state/gateway" ]
}

@test "down uninstalls, deletes the namespace and the record" {
  on postgres; on kafka
  run "$script" down kafka
  [ "$status" -eq 0 ]
  grep -q "delete -k $deploy/components/kafka/manifests" "$log"
  grep -q "delete namespace vivara-kafka" "$log"
  [ ! -e "$state/kafka" ]
}

@test "down --force removes a core component" {
  on gateway
  run "$script" down gateway --force
  [ "$status" -eq 0 ]
  [ ! -e "$state/gateway" ]
}

@test "profile switches on its components and off optional ones outside it, dependents first" {
  on postgres; on kafka; on connect
  run "$script" profile min
  [ "$status" -eq 0 ]
  [ -e "$state/keycloak" ] && [ -e "$state/gateway" ] && [ -e "$state/postgres" ]
  [ ! -e "$state/kafka" ] && [ ! -e "$state/connect" ]
  [ "$(line_of "delete namespace vivara-connect")" -lt "$(line_of "delete namespace vivara-kafka")" ]
}

@test "status lists components, on or off, with declared and measured memory" {
  on postgres
  run "$script" status
  [ "$status" -eq 0 ]
  [[ $output == *"postgres"*"core"*"on"*"128"*"128"* ]]
  [[ $output == *"kafka"*"optional"*"off"*"128"*"-"* ]]
}

@test "every cluster call targets the k3d-vivara context" {
  run "$script" up keycloak
  [ "$status" -eq 0 ]
  ! grep -E '^kubectl ' "$log" | grep -v -- '--context k3d-vivara'
  ! grep -E '^helm ' "$log" | grep -v -- '--kube-context k3d-vivara'
}

@test "fails clearly when the k3d-vivara context does not exist" {
  NO_CONTEXT=1 run "$script" up keycloak
  [ "$status" -eq 1 ]
  [[ $output == *"task cluster:up"* ]]
}

@test "task cluster:up creates the k3d cluster with the pinned k3s image" {
  root="$BATS_TEST_DIRNAME/../.."
  grep -q '^K3S_VERSION=v[0-9.]*-k3s[0-9]*$' "$root/tools/versions.env"
  run task --taskfile "$root/Taskfile.yml" --dry cluster:up
  [[ $output == *"k3d cluster create --config deploy/local/k3d.yaml --image"*"rancher/k3s:"* ]]
  [ "$(yq -r '.metadata.name' "$root/deploy/local/k3d.yaml")" = vivara ]
  yq -r '.options.k3s.extraArgs[].arg' "$root/deploy/local/k3d.yaml" >"$BATS_TEST_TMPDIR/args"
  grep -qx -- '--disable=traefik' "$BATS_TEST_TMPDIR/args"
  grep -qx -- '--disable=gateway-api-crd' "$BATS_TEST_TMPDIR/args"
}
