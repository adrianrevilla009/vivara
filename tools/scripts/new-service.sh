#!/usr/bin/env bash
# Creates a service by copying the reference service, its contracts and its
# deployment component under a new name, and registers its modules and profiles.
# The result builds, passes the gate and deploys as it is; then replace the
# sample `Item` with the service's own aggregates.
# Usage: new-service.sh <name>     lower-case, e.g. food-catalog
set -euo pipefail

root=${VIVARA_ROOT:-$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)}
name=${1:-}
cd "$root"

die() { echo "new-service: $*" >&2; exit 2; }
[[ $name =~ ^[a-z][a-z0-9]*(-[a-z0-9]+)*$ && ${#name} -ge 3 && ${#name} -le 40 ]] ||
  die "the name must be 3 to 40 lower-case letters, digits and single dashes: '$name'"
[[ $name != platform* && $name != reference && $name != vivara* ]] || die "'$name' is reserved"
for path in "services/$name" "contracts/openapi/$name" "contracts/events/$name" "deploy/components/$name"; do
  [[ ! -e $path ]] || die "$path already exists"
done

for file in deploy/components/*/component.yaml; do
  [[ $(yq .namespace "$file") != "vivara-$name" ]] || die "the namespace vivara-$name belongs to $(yq .name "$file")"
done

package=${name//-/}                                              # foodcatalog: Kotlin packages have no dashes
class=$(sed -E 's/(^|-)([a-z0-9])/\U\2/g' <<<"$name")            # FoodCatalog
[[ ! $package =~ ^(as|break|class|continue|do|else|false|for|fun|if|in|interface|is|null|object|package|return|super|this|throw|true|try|typealias|typeof|val|var|when|while)$ ]] ||
  die "'$package' is a Kotlin keyword"

# Tracked and new files only: build output stays behind.
git ls-files -co --exclude-standard -- services/reference contracts/openapi/reference contracts/events/reference deploy/components/reference |
  while IFS= read -r source; do
    [[ -f $source ]] || continue
    target=$(sed -E -e "s#^(services|contracts/openapi|contracts/events|deploy/components)/reference/#\1/$name/#" \
      -e "s#/vivara/reference/#/vivara/$package/#" -e "s#Reference([A-Z])#$class\1#g" <<<"$source")
    mkdir -p "$(dirname "$target")"
    # Packages first: everywhere else the name keeps its dashes.
    sed -E -e "s/vivara\.reference(\.(domain|application|adapters|bootstrap|v[0-9])|\"|$)/vivara.$package\1/g" \
      -e "s/Reference([A-Z])/$class\1/g" \
      -e "s/Reference service/${class} service/g" \
      -e "s/\breference\b/$name/g" "$source" >"$target"
    [[ ! -x $source ]] || chmod +x "$target"
  done

# The copy has no signed image yet; main-build writes the digest after the first merge.
yq -i "(.images[] | select(.name == \"$name\")) |= {\"name\": .name, \"newName\": .newName, \"newTag\": \"main\"}" \
  "deploy/components/$name/manifests/kustomization.yaml"

modules=$(printf '    <module>services/'"$name"'/%s</module>\\n' domain application adapters-in adapters-out bootstrap)
sed -i "s#^    <module>tools/image-probe</module>#${modules}&#" pom.xml
for profile in dev full; do
  echo "  - $name" >>"deploy/profiles/$profile.yaml"
done

echo "Created services/$name, contracts/{openapi,events}/$name and deploy/components/$name."
echo "Next: task gate, then model the domain in services/$name/domain."
