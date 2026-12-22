#!/usr/bin/env bash
# Creates one Argo CD application per component, so the stack shows up in Argo
# CD. Sync is manual: `stack.sh` stays the way components are switched on and
# off, and Argo CD shows what Git says and lets you compare.
set -euo pipefail

context=${STACK_CONTEXT:?} namespace=${STACK_NAMESPACE:?} components=${STACK_COMPONENTS_DIR:?}
repo=${VIVARA_REPO_URL:-https://github.com/adrianrevilla009/vivara}
revision=${VIVARA_REVISION:-main}

out=$(mktemp)
trap 'rm -f "$out"' EXIT

for file in "$components"/*/component.yaml; do
  c=$(yq -r .name "$file")
  cdir="components/$c"
  chart=$(yq -r '.helm.chart // ""' "$file")
  {
    echo '---'
    echo "apiVersion: argoproj.io/v1alpha1"
    echo "kind: Application"
    echo "metadata:"
    echo "  name: $c"
    echo "  labels:"
    echo "    vivara.io/component: $c"
    echo "    vivara.io/group: $(yq -r .group "$file")"
    echo "spec:"
    echo "  project: default"
    echo "  destination:"
    echo "    server: https://kubernetes.default.svc"
    echo "    namespace: $(yq -r .namespace "$file")"
    echo "  sources:"
    if [[ -n $chart ]]; then
      if [[ $chart == oci://* ]]; then
        echo "    - repoURL: $chart"
      else
        echo "    - repoURL: $(yq -r .helm.repo "$file")"
        echo "      chart: $chart"
      fi
      echo "      targetRevision: \"$(yq -r .helm.version "$file")\""
      echo "      helm:"
      echo "        releaseName: $(yq -r .helm.release "$file")"
      if [[ -n $(yq -r '.helm.values // ""' "$file") ]]; then
        echo "        valueFiles: [\$values/deploy/$cdir/$(yq -r .helm.values "$file")]"
      fi
      echo "    - repoURL: $repo"
      echo "      targetRevision: $revision"
      echo "      ref: values"
    fi
    if [[ -n $(yq -r '.manifests // ""' "$file") ]]; then
      echo "    - repoURL: $repo"
      echo "      targetRevision: $revision"
      echo "      path: deploy/$cdir/$(yq -r .manifests "$file")"
    fi
  } >>"$out"
done

kubectl --context "$context" -n "$namespace" apply -f "$out"
