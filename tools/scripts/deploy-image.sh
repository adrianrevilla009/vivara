#!/usr/bin/env bash
# Writes the image a component runs into its kustomization, so Git says exactly
# what is deployed.
# Usage: deploy-image.sh <name> <repository>@sha256:<digest> | <repository>:<tag>
# Prints the changed file; does nothing for an image no component runs.
set -euo pipefail

name=${1:?image name} ref=${2:?image reference}
root=${VIVARA_DEPLOY_DIR:-$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)/deploy}

case $ref in
  *@sha256:*)
    [[ $ref =~ @sha256:[0-9a-f]{64}$ ]] || { echo "not a digest: $ref" >&2; exit 2; }
    field=digest repository=${ref%@*} value=${ref#*@} ;;
  *:*) field=newTag repository=${ref%:*} value=${ref##*:} ;;
  *) echo "the reference needs a digest or a tag: $ref" >&2; exit 2 ;;
esac

export name repository value
for file in "$root"/components/*/manifests/kustomization.yaml; do
  [[ $(yq '[.images // [] | .[] | select(.name == strenv(name))] | length' "$file") != 0 ]] || continue
  yq -i "(.images[] | select(.name == strenv(name))) |=
    {\"name\": .name, \"newName\": strenv(repository), \"$field\": strenv(value)}" "$file"
  echo "$file"
done
