#!/usr/bin/env bash
# Stack profiles: components described by deploy/components/<name>/component.yaml
# and profiles in deploy/profiles/<name>.yaml (ADR 0005).
#
# Usage: stack.sh <command> [args]
#   check                     validate components and profiles (no cluster)
#   plan <component>          print the install order, dependencies first
#   render <profile> [dir]    render every component of a profile and validate
#                             the output with kubeconform (no cluster)
#
# Needs: yq (mikefarah v4); render also needs helm, kubectl and kubeconform.
set -euo pipefail

repo_root=$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)
deploy=${VIVARA_DEPLOY_DIR:-$repo_root/deploy}
components_dir="$deploy/components"
profiles_dir="$deploy/profiles"

allowed_fields=" name description group layer namespace needs memoryMi helm manifests ready "
allowed_helm_fields=" chart repo version release values "

die() { echo "stack: $*" >&2; exit 1; }
usage() { sed -n '5,10p' "$0" >&2; exit 2; }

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
      --namespace "$ns" --include-crds)
    [[ $chart == oci://* ]] || args+=(--repo "$(get "$c" .helm.repo)")
    [[ -z $(get "$c" .helm.values) ]] || args+=(--values "$dir/$(get "$c" .helm.values)")
    helm "${args[@]}" >>"$out"
  fi
  if [[ -n $(get "$c" .manifests) ]]; then
    printf '\n---\n' >>"$out"
    kubectl kustomize "$dir/$(get "$c" .manifests)" >>"$out"
  fi
}

cmd_render() {
  local p=${1:-} out=${2:-} c
  [[ -n $p ]] || usage
  out=${out:-$(mktemp -d)}
  rm -rf "$out"
  mkdir -p "$out"
  local members
  mapfile -t members < <(profile_components "$p")
  [[ ${#members[@]} -gt 0 ]] || die "profile $p has no components"
  for c in $(plan "${members[@]}"); do
    echo "render $c"
    render_component "$c" "$out/$c.yaml"
  done
  # Core kinds use the upstream schemas; CRDs use the community catalog.
  kubeconform -strict -summary -ignore-missing-schemas \
    -schema-location default \
    -schema-location 'https://raw.githubusercontent.com/datreeio/CRDs-catalog/main/{{.Group}}/{{.ResourceKind}}_{{.ResourceAPIVersion}}.json' \
    "$out"
}

command=${1:-}
[[ $# -gt 0 ]] && shift
case $command in
  check) cmd_check ;;
  plan) [[ $# -ge 1 ]] || usage; plan "$@" ;;
  render) cmd_render "$@" ;;
  *) usage ;;
esac
