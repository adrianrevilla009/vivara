#!/usr/bin/env bash
# Stack profiles: components described by deploy/components/<name>/component.yaml
# and profiles in deploy/profiles/<name>.yaml (ADR 0005).
#
# Usage: stack.sh <command> [args]
#   check                     validate components and profiles (no cluster)
#   plan <component>          print the install order, dependencies first
#   render <profile> [dir]    render every component of a profile and validate
#                             the output with kubeconform (no cluster)
#   up <component>            install the component and its dependencies
#   down <component> [--force] uninstall it (refused while needed; core needs --force)
#   status                    on or off, declared and measured memory (MiB)
#   profile <profile>         switch on the profile, switch off optional extras
#
# Cluster commands only ever target the k3d-vivara context.
# VIVARA_PUBLIC_URL=https://<host>: browsers reach the app, sign-in and payment pages at this one address
# (tools/scripts/preview.sh, ADR 0021). Routes keep their local names; the proxy in front translates.
# Needs: yq (mikefarah v4); render also needs helm, kubectl and kubeconform.
set -euo pipefail

repo_root=$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)
deploy=${VIVARA_DEPLOY_DIR:-$repo_root/deploy}
components_dir="$deploy/components"
# shellcheck source=../versions.env
source "$repo_root/tools/versions.env"
# Pinned commit of github.com/datreeio/CRDs-catalog (CRD schemas for kubeconform).
CRD_CATALOG_REF=6e41066928e40c53fca051e347546547ec96bb43
profiles_dir="$deploy/profiles"

allowed_fields=" name description group layer namespace needs memoryMi prepare after cleanup helm manifests ready "
allowed_helm_fields=" chart repo version release values takeOwnership "

context=k3d-vivara
state_ns=vivara-system
timeout=${STACK_TIMEOUT:-600s}
public_url=${VIVARA_PUBLIC_URL:-}

die() { echo "stack: $*" >&2; exit 1; }
usage() { sed -n '5,16p' "$0" >&2; exit 2; }
k() { kubectl --context "$context" "$@"; }
h() { helm --kube-context "$context" "$@"; }

[[ -z $public_url || $public_url =~ ^https://[a-z0-9.-]+$ ]] || die "VIVARA_PUBLIC_URL must be https://<host>"

# manifests <directory>: its objects, with the public address in place of the local ones.
manifests() {
  if [[ -z $public_url ]]; then
    kubectl kustomize "$1"
  else
    kubectl kustomize "$1" | sed -E "s#https://(app|auth|pay)\.vivara\.localhost#$public_url#g; s#wss://app\.vivara\.localhost#wss://${public_url#https://}#g"
  fi
}
apply_manifests() {
  if [[ -z $public_url ]]; then
    k apply -k "$1" --server-side --force-conflicts
  else
    manifests "$1" | k apply --server-side --force-conflicts -f -
  fi
}

file_of() { echo "$components_dir/$1/component.yaml"; }
# get <component> <yq path>: a scalar field, empty if absent.
get() { yq -r "$2 // \"\"" "$(file_of "$1")"; }
needs_of() { yq -r '.needs // [] | .[]' "$(file_of "$1")"; }

all_components() {
  local f
  for f in "$components_dir"/*/component.yaml; do
    [[ -e $f ]] || continue
    f=${f%/component.yaml}
    echo "${f##*/}"
  done
}

all_profiles() {
  local f
  for f in "$profiles_dir"/*.yaml; do
    [[ -e $f ]] || continue
    f=${f##*/}
    echo "${f%.yaml}"
  done
}

profile_components() {
  local f="$profiles_dir/$1.yaml"
  [[ -f $f ]] || die "unknown profile $1"
  yq -r '.components // [] | .[]' "$f"
}

is_component() { [[ -f $(file_of "$1") ]]; }

# Field checks for one component; prints one line per problem.
check_component() {
  local c=$1 dir="$components_dir/$1" key value
  while read -r key; do
    [[ $allowed_fields == *" $key "* ]] || echo "$c: unknown field $key"
  done < <(yq -r 'keys | .[]' "$(file_of "$c")")

  [[ $(get "$c" .name) == "$c" ]] || echo "$c: name must match its directory"
  [[ -n $(get "$c" .description) ]] || echo "$c: description is required"
  [[ -n $(get "$c" .group) ]] || echo "$c: group is required"
  value=$(get "$c" .layer)
  [[ $value == core || $value == optional ]] || echo "$c: layer must be core or optional"
  [[ $(get "$c" .namespace) =~ ^[a-z0-9]([a-z0-9-]*[a-z0-9])?$ ]] ||
    echo "$c: namespace must be a valid Kubernetes name"
  [[ $(get "$c" .memoryMi) =~ ^[1-9][0-9]*$ ]] || echo "$c: memoryMi must be a positive integer"

  local helm manifests
  helm=$(get "$c" .helm.chart)
  manifests=$(get "$c" .manifests)
  [[ -n $helm || -n $manifests || -n $(get "$c" .helm) ]] || echo "$c: needs helm, manifests or both"
  if [[ $(yq -r 'has("helm")' "$(file_of "$c")") == true ]]; then
    while read -r key; do
      [[ $allowed_helm_fields == *" $key "* ]] || echo "$c: unknown field helm.$key"
    done < <(yq -r '.helm | keys | .[]' "$(file_of "$c")")
    [[ -n $helm ]] || echo "$c: helm.chart is required"
    [[ $(get "$c" .helm.version) =~ ^v?[0-9]+\.[0-9]+\.[0-9]+([-+][0-9A-Za-z.-]+)?$ ]] ||
      echo "$c: helm.version must be an exact version"
    [[ -n $(get "$c" .helm.release) ]] || echo "$c: helm.release is required"
    [[ $helm == oci://* || -n $(get "$c" .helm.repo) ]] ||
      echo "$c: helm.repo is required unless the chart is oci://"
    value=$(get "$c" .helm.values)
    [[ -z $value || -f $dir/$value ]] || echo "$c: helm.values file $value does not exist"
  fi
  if [[ -n $manifests ]]; then
    [[ -f $dir/$manifests/kustomization.yaml ]] ||
      echo "$c: manifests directory $manifests has no kustomization.yaml"
  fi

  for field in prepare after cleanup; do
    value=$(get "$c" ".$field")
    [[ -z $value || -x $dir/$value ]] || echo "$c: $field script $value is missing or not executable"
  done

  local bad
  bad=$(yq -r '[(.ready // [])[] | select(.rollout == null and (.resource == null or .condition == null))] | length' "$(file_of "$c")")
  [[ $bad == 0 ]] || echo "$c: each ready entry needs rollout, or resource and condition"

  while read -r value; do
    [[ -z $value ]] || is_component "$value" || echo "$c: needs unknown component $value"
  done < <(needs_of "$c")
}

# Depth-first walk that prints dependencies before dependents; fails on a cycle.
# Uses the globals `visited` and `visiting` (space-separated names).
visit() {
  local c=$1 dep
  [[ " $visited " == *" $c "* ]] && return 0
  [[ " $visiting " == *" $c "* ]] && die "dependency cycle through $c"
  is_component "$c" || die "unknown component $c"
  visiting+=" $c"
  while read -r dep; do
    [[ -z $dep ]] || visit "$dep"
  done < <(needs_of "$c")
  visiting=${visiting/ $c/}
  visited+=" $c"
  echo "$c"
}

# plan <component...>: install order for the components and their dependencies.
plan() {
  visited="" visiting=""
  local c
  for c in "$@"; do visit "$c"; done
}

check_profile() {
  local p=$1 c dep
  local members
  members=" $(profile_components "$p" | tr '\n' ' ') "
  for c in $members; do
    if ! is_component "$c"; then
      echo "profile $p: unknown component $c"
      continue
    fi
    while read -r dep; do
      [[ -z $dep || $members == *" $dep "* ]] ||
        echo "profile $p: $c needs $dep, which is not in the profile"
    done < <(needs_of "$c")
  done
  for c in $(all_components); do
    [[ $(get "$c" .layer) != core || $members == *" $c "* ]] ||
      echo "profile $p: core component $c is missing"
  done
}

cmd_check() {
  local problems="" c p count_c=0 count_p=0
  for c in $(all_components); do
    problems+=$(check_component "$c")$'\n'
    count_c=$((count_c + 1))
  done
  # Cycles: only once every dependency exists.
  if [[ -z ${problems//$'\n'/} ]]; then
    local names
    mapfile -t names < <(all_components)
    problems+=$( (plan "${names[@]}" >/dev/null) 2>&1 || true)$'\n'
  fi
  for p in $(all_profiles); do
    problems+=$(check_profile "$p")$'\n'
    count_p=$((count_p + 1))
  done
  problems=$(grep -v '^$' <<<"$problems" || true)
  if [[ -n $problems ]]; then
    echo "$problems" >&2
    exit 1
  fi
  echo "$count_c components, $count_p profiles: ok"
}

render_component() {
  local c=$1 out=$2 dir="$components_dir/$1" ns chart
  ns=$(get "$c" .namespace)
  chart=$(get "$c" .helm.chart)
  : >"$out"
  if [[ -n $chart ]]; then
    local args=(template "$(get "$c" .helm.release)" "$chart" --version "$(get "$c" .helm.version)"
      --namespace "$ns" --include-crds --kube-version "$(sed -E 's/^v//; s/-.*//' <<<"$K3S_VERSION")")
    [[ $chart == oci://* ]] || args+=(--repo "$(get "$c" .helm.repo)")
    [[ -z $(get "$c" .helm.values) ]] || args+=(--values "$dir/$(get "$c" .helm.values)")
    helm "${args[@]}" >>"$out"
  fi
  if [[ -n $(get "$c" .manifests) ]]; then
    printf '\n---\n' >>"$out"
    manifests "$dir/$(get "$c" .manifests)" >>"$out"
  fi
}

cmd_render() {
  local p=${1:-} out=${2:-} c
  [[ -n $p ]] || usage
  out=${out:-$(mktemp -d)}
  mkdir -p "$out"
  rm -f "$out"/*.yaml # only rendered files, never the directory itself
  local members order
  mapfile -t members < <(profile_components "$p")
  [[ ${#members[@]} -gt 0 ]] || die "profile $p has no components"
  order=$(plan "${members[@]}") || exit 1
  for c in $order; do
    echo "render $c"
    render_component "$c" "$out/$c.yaml"
  done
  validate "$out"
}

# Core kinds must match the pinned Kubernetes version's schemas; custom
# resources use the community CRD catalog at a pinned commit and are skipped
# (and listed) when it has no schema for them.
# Each kind is asked for in the one place that can have it: the cache does not keep that a schema is missing.
builtin=("" v1 apps autoscaling batch policy {admissionregistration,apiregistration,certificates,coordination,discovery}.k8s.io
  {events,networking,node,rbac.authorization,scheduling,storage}.k8s.io)
schemas="https://raw.githubusercontent.com/{{if or$(printf ' (eq .Group "%s")' "${builtin[@]}")}}"
schemas+='yannh/kubernetes-json-schema/master/{{.NormalizedKubernetesVersion}}-standalone{{.StrictSuffix}}/{{.ResourceKind}}{{.KindSuffix}}'
schemas+="{{else}}datreeio/CRDs-catalog/$CRD_CATALOG_REF/{{.Group}}/{{.ResourceKind}}_{{.ResourceAPIVersion}}{{end}}.json"
validate() {
  local report wait cache=$repo_root/.cache/schemas
  mkdir -p "$cache"
  # Every profile asks for the same schemas, and GitHub turns away who asks too often.
  for wait in 10 40 0; do
    # CRDs come from upstream charts; the API server checks them in the smoke test.
    report=$(kubeconform -strict -verbose -output json -ignore-missing-schemas -skip CustomResourceDefinition \
      -cache "$cache" \
      -kubernetes-version "$(sed -E 's/^v//; s/-.*//' <<<"$K3S_VERSION")" \
      -schema-location "$schemas" \
      "$1") && break
    if [[ $wait == 0 || $report != *"failed downloading schema"* ]]; then
      echo "$report" >&2
      die "kubeconform found invalid resources"
    fi
    sleep "$wait"
  done
  local core_skipped
  core_skipped=$(yq -r '.resources[] | select(.status == "statusSkipped" and .kind != "CustomResourceDefinition")
    | select((.version | test("^([^./]+/)?v[0-9]")) or (.version | test("\\.k8s\\.io/")))
    | .kind + " " + .version' <<<"$report")
  [[ -z $core_skipped ]] || die "no schema for core kinds (wrong apiVersion?):"$'\n'"$core_skipped"
  yq -r '.resources | "valid: " + ([.[] | select(.status == "statusValid")] | length | tostring)
    + ", skipped custom resources: " + ([.[] | select(.status == "statusSkipped") | .kind] | unique | join(" "))' <<<"$report"
}

# ---- cluster commands -------------------------------------------------------

require_cluster() {
  k config get-contexts "$context" >/dev/null 2>&1 ||
    die "no $context context: create the cluster with 'task cluster:up'"
}

is_on() { k -n "$state_ns" get configmap "component-$1" >/dev/null 2>&1; }

on_components() {
  local cm
  for cm in $(k -n "$state_ns" get configmaps -l vivara.io/stack=component -o name 2>/dev/null); do
    echo "${cm#configmap/component-}"
  done
}

# retry <attempts> <command...>: CRDs and webhooks may need a moment after a chart.
retry() {
  local n=$1 i
  shift
  for ((i = 1; i <= n; i++)); do
    "$@" && return 0
    [[ $i -lt $n ]] && sleep "${STACK_RETRY_DELAY:-10}"
  done
  return 1
}

wait_ready() {
  local c=$1 ns=$2 i count rollout resource condition
  count=$(yq -r '.ready // [] | length' "$(file_of "$c")")
  for ((i = 0; i < count; i++)); do
    rollout=$(yq -r ".ready[$i].rollout // \"\"" "$(file_of "$c")")
    if [[ -n $rollout ]]; then
      retry 30 k -n "$ns" get "$rollout" >/dev/null 2>&1 || die "$c: $rollout was never created"
      k -n "$ns" rollout status "$rollout" --timeout "$timeout"
    else
      resource=$(yq -r ".ready[$i].resource" "$(file_of "$c")")
      condition=$(yq -r ".ready[$i].condition" "$(file_of "$c")")
      retry 30 k -n "$ns" get "$resource" >/dev/null 2>&1 || die "$c: $resource was never created"
      k -n "$ns" wait --for="condition=$condition" "$resource" --timeout "$timeout"
    fi
  done
}

install() {
  local c=$1 dir="$components_dir/$1" ns chart
  ns=$(get "$c" .namespace)
  echo "==> on: $c (namespace $ns)"
  k get namespace "$state_ns" >/dev/null 2>&1 || k create namespace "$state_ns"
  k get namespace "$ns" >/dev/null 2>&1 || k create namespace "$ns"
  k label namespace "$ns" vivara.io/component="$c" app.kubernetes.io/part-of=vivara --overwrite >/dev/null
  if [[ -n $(get "$c" .prepare) ]]; then
    STACK_CONTEXT=$context STACK_NAMESPACE=$ns "$dir/$(get "$c" .prepare)" || die "$c: prepare failed"
  fi
  chart=$(get "$c" .helm.chart)
  if [[ -n $chart ]]; then
    local args=(upgrade --install "$(get "$c" .helm.release)" "$chart" --version "$(get "$c" .helm.version)"
      --namespace "$ns" --timeout "$timeout")
    [[ $chart == oci://* ]] || args+=(--repo "$(get "$c" .helm.repo)")
    [[ -z $(get "$c" .helm.values) ]] || args+=(--values "$dir/$(get "$c" .helm.values)")
    # For charts that ship objects k3s already installed (Gateway API policies).
    if [[ $(get "$c" .helm.takeOwnership) == true ]]; then
      args+=(--take-ownership)
      # `upgrade --install` ignores --take-ownership on a first install.
      if ! h status "$(get "$c" .helm.release)" --namespace "$ns" >/dev/null 2>&1; then
        args[0]=install
        args=("${args[@]:0:1}" "${args[@]:2}")
      fi
    fi
    h "${args[@]}"
  fi
  if [[ -n $(get "$c" .manifests) ]]; then
    retry 6 apply_manifests "$dir/$(get "$c" .manifests)" ||
      die "$c: could not apply $dir/$(get "$c" .manifests)"
  fi
  wait_ready "$c" "$ns"
  if [[ -n $(get "$c" .after) ]]; then
    STACK_CONTEXT=$context STACK_NAMESPACE=$ns STACK_COMPONENTS_DIR=$components_dir \
      "$dir/$(get "$c" .after)" || die "$c: after hook failed"
  fi
  k -n "$state_ns" create configmap "component-$c" \
    --from-literal=memoryMi="$(get "$c" .memoryMi)" >/dev/null
  k -n "$state_ns" label configmap "component-$c" vivara.io/stack=component >/dev/null
}

uninstall() {
  local c=$1 dir="$components_dir/$1" ns
  ns=$(get "$c" .namespace)
  echo "==> off: $c"
  # Cleanup runs while the component's operators still work (finalizers).
  if [[ -n $(get "$c" .cleanup) ]]; then
    STACK_CONTEXT=$context STACK_NAMESPACE=$ns "$dir/$(get "$c" .cleanup)" || echo "stack: $c: cleanup failed, continuing" >&2
  fi
  [[ -z $(get "$c" .manifests) ]] ||
    k delete -k "$dir/$(get "$c" .manifests)" --ignore-not-found --wait=false || true
  [[ -z $(get "$c" .helm.chart) ]] ||
    h uninstall "$(get "$c" .helm.release)" --namespace "$ns" --ignore-not-found || true
  k delete namespace "$ns" --ignore-not-found --timeout "$timeout"
  k -n "$state_ns" delete configmap "component-$c" --ignore-not-found >/dev/null
}

cmd_up() {
  local c order
  require_cluster
  order=$(plan "$@") || exit 1
  for c in $order; do
    is_on "$c" || install "$c"
  done
}

cmd_down() {
  local c=${1:-} force=${2:-} d
  [[ -n $c ]] || usage
  is_component "$c" || die "unknown component $c"
  require_cluster
  if [[ $(get "$c" .layer) == core && $force != --force ]]; then
    die "$c is a core component; use --force to switch it off"
  fi
  for d in $(on_components); do
    [[ $d != "$c" ]] && is_component "$d" && grep -qx "$c" < <(needs_of "$d") &&
      die "$d needs $c; switch $d off first"
  done
  uninstall "$c"
}

cmd_profile() {
  local p=${1:-} c members extra=() order
  [[ -n $p ]] || usage
  require_cluster
  members=" $(profile_components "$p" | tr '\n' ' ') "
  # shellcheck disable=SC2086 # members is a space-separated list of names
  cmd_up $members
  for c in $(on_components); do
    is_component "$c" || continue
    [[ $members == *" $c "* || $(get "$c" .layer) == core ]] || extra+=("$c")
  done
  [[ ${#extra[@]} -gt 0 ]] || return 0
  # Dependents first: the reverse of the install order.
  order=$(plan "${extra[@]}" | tac) || exit 1
  for c in $order; do
    [[ " ${extra[*]} " == *" $c "* ]] && is_on "$c" && uninstall "$c"
  done
  return 0
}

measured_mi() {
  local ns=$1
  # Memory column in Ki, Mi or Gi (or bytes); anything else counts as zero.
  k top pods -n "$ns" --no-headers 2>/dev/null |
    awk '{ v=$3; u=v; sub(/^[0-9.]+/, "", u); sub(/[A-Za-z]+$/, "", v)
           if (v !~ /^[0-9.]+$/) next
           if (u == "Ki") v/=1024; else if (u == "Gi") v*=1024; else if (u == "") v/=1048576; else if (u != "Mi") next
           t+=v; n++ }
         END { if (n) printf "%d\n", t + 0.5; else print "-" }' || echo -
}

cmd_status() {
  local c state measured total_d=0 total_m=0
  require_cluster
  printf '%-16s %-10s %-9s %-4s %10s %10s\n' COMPONENT GROUP LAYER ON DECLARED MEASURED
  for c in $(all_components); do
    if is_on "$c"; then
      state=on
      measured=$(measured_mi "$(get "$c" .namespace)")
      total_d=$((total_d + $(get "$c" .memoryMi)))
      [[ $measured == - || ! $measured =~ ^[0-9]+$ ]] || total_m=$((total_m + measured))
    else
      state=off measured=-
    fi
    printf '%-16s %-10s %-9s %-4s %10s %10s\n' "$c" "$(get "$c" .group)" "$(get "$c" .layer)" \
      "$state" "$(get "$c" .memoryMi)" "$measured"
  done
  printf '%-16s %-10s %-9s %-4s %10s %10s\n' total "" "" "" "$total_d" "$total_m"
}

command=${1:-}
[[ $# -gt 0 ]] && shift
case $command in
  check) cmd_check ;;
  plan) [[ $# -ge 1 ]] || usage; plan "$@" ;;
  render) cmd_render "$@" ;;
  up) [[ $# -ge 1 ]] || usage; cmd_up "$@" ;;
  down) cmd_down "$@" ;;
  status) cmd_status ;;
  profile) cmd_profile "$@" ;;
  *) usage ;;
esac
