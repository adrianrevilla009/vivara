#!/usr/bin/env bash
# Builds and publishes the container images of the repository (ADR 0006).
#   image.sh list                   modules that set <image.name>: "<module> <name>"
#   image.sh build                  build, scan and describe (SBOM) every image
#   image.sh push <registry> <tag>  push the built images, record their digests
#   image.sh sign <registry>        sign and attest the pushed images, by digest
#   image.sh rescan <registry>      scan the published `main` tag of every image
#
# Images travel between the steps as tarballs in .cache/images/<name>/ (image.tar,
# sbom.cdx.json, digest). So Maven and its plugins run only in `build`, which
# needs no credentials, and what is pushed is exactly what was scanned.
set -euo pipefail

repo_root=$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)
cd "$repo_root"
out=.cache/images

list() {
  local module name
  while IFS= read -r module; do
    name=$(sed -n 's#.*<image.name>\(.*\)</image.name>.*#\1#p' "$module/pom.xml")
    if [[ -n $name ]]; then echo "$module $name"; fi
  done < <(sed -n 's#.*<module>\(.*\)</module>.*#\1#p' pom.xml)
}

scan() {
  trivy image --quiet --scanners vuln,secret --severity HIGH,CRITICAL \
    --ignore-unfixed --skip-version-check --exit-code 1 "$@"
}

build() {
  local version module name dir
  # Full coordinates: the goal also visits modules that do not inherit platform-parent.
  version=$(sed -n 's#.*<jib-maven-plugin.version>\(.*\)</jib.*#\1#p' parent/platform-parent/pom.xml)
  rm -rf "$out"
  while read -r module name; do
    dir="$out/$name"
    mkdir -p "$dir"
    echo "==> $name: build"
    # Tests ran in the gate; here they would only repeat.
    ./mvnw -B -ntp -q package "com.google.cloud.tools:jib-maven-plugin:$version:buildTar" \
      -pl "$module" -am -DskipTests "-Djib.containerize=:$(basename "$module")" "-Djib.to.image=$name" </dev/null
    mv "$module/target/jib-image.tar" "$dir/image.tar"
    echo "==> $name: scan and SBOM"
    scan --input "$dir/image.tar"
    syft scan --quiet "docker-archive:$dir/image.tar" -o "cyclonedx-json=$dir/sbom.cdx.json"
  done < <(list)
}

push() {
  local dir name ref
  for dir in "$out"/*/; do
    name=$(basename "$dir")
    ref=$(crane push "$dir/image.tar" "$1/$name:$2")
    echo "${ref##*@}" >"$dir/digest"
    echo "==> pushed $1/$name:$2@${ref##*@}"
  done
}

sign() {
  local dir ref
  for dir in "$out"/*/; do
    ref="$1/$(basename "$dir")@$(cat "$dir/digest")"
    echo "==> sign and attest $ref"
    cosign sign --yes "$ref"
    cosign attest --yes --type cyclonedx --predicate "$dir/sbom.cdx.json" "$ref"
    # A moving tag for the nightly rescan, set only once the image is signed.
    # Deployments use the digest.
    crane tag "$ref" main
  done
}

rescan() {
  local name failed=0
  while read -r _ name; do
    echo "==> $1/$name:main"
    scan "$1/$name:main" || failed=1
  done < <(list)
  return "$failed"
}

case ${1:-} in
  list) list ;;
  build) build ;;
  push) push "${2:?registry}" "${3:?tag}" ;;
  sign) sign "${2:?registry}" ;;
  rescan) rescan "${2:?registry}" ;;
  *) sed -n '2,8p' "$0" >&2; exit 2 ;;
esac
