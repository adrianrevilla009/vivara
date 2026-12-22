#!/usr/bin/env bash
# Builds and publishes the container images of the repository (ADR 0006).
#   image.sh list                   modules that set <image.name>, and the web app: "<module> <name>"
#   image.sh build                  build, scan and describe (SBOM) every image
#   image.sh tar <name> <ref> <file>  build one image, named <ref>, without scanning it (local clusters)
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
  # The web app is not a Maven module: Vite builds it, its Dockerfile adds nginx.
  if [[ -f web/Dockerfile ]]; then echo "web web"; fi
}

scan() {
  trivy image --quiet --scanners vuln,secret --severity HIGH,CRITICAL \
    --ignore-unfixed --skip-version-check --exit-code 1 "$@"
}

# tarball <module> <image reference> <file>
tarball() {
  local version
  if [[ $1 == web ]]; then
    (cd web && npm ci --no-audit --no-fund --silent && npm run --silent build)
    docker build --quiet --platform linux/amd64 --tag "$2" web >/dev/null
    docker save "$2" --output "$3"
    return
  fi
  # Full coordinates: the goal also visits modules that do not inherit platform-parent.
  version=$(sed -n 's#.*<jib-maven-plugin.version>\(.*\)</jib.*#\1#p' parent/platform-parent/pom.xml)
  # Tests ran in the gate; here they would only repeat.
  ./mvnw -B -ntp -q package "com.google.cloud.tools:jib-maven-plugin:$version:buildTar" \
    -pl "$1" -am -DskipTests "-Djib.containerize=:$(artifact "$1")" "-Djib.to.image=$2" </dev/null
  mv "$1/target/jib-image.tar" "$3"
}

# The module's own artifact id; its directory name is not unique (every service has a bootstrap).
artifact() { sed '/<parent>/,/<\/parent>/d' "$1/pom.xml" | sed -n 's#.*<artifactId>\(.*\)</artifactId>.*#\1#p' | head -n 1; }

tar_one() {
  local module
  module=$(list | awk -v name="$1" '$2 == name { print $1 }')
  [[ -n $module ]] || { echo "no module builds the image $1" >&2; exit 1; }
  tarball "$module" "$2" "$3"
}

build() {
  local module name dir
  rm -rf "$out"
  while read -r module name; do
    dir="$out/$name"
    mkdir -p "$dir"
    echo "==> $name: build"
    tarball "$module" "$name" "$dir/image.tar"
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
  tar) tar_one "${2:?name}" "${3:?reference}" "${4:?file}" ;;
  push) push "${2:?registry}" "${3:?tag}" ;;
  sign) sign "${2:?registry}" ;;
  rescan) rescan "${2:?registry}" ;;
  *) sed -n '2,9p' "$0" >&2; exit 2 ;;
esac
