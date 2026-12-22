#!/usr/bin/env bash
# Builds and publishes the container images of the repository (ADR 0006).
#   image.sh list                      modules that set <image.name>: "<module> <name>"
#   image.sh publish <registry> <tag>  for every image: build, scan, SBOM, push
#                                      <registry>/<name>:<tag> and check the digest
#   image.sh sign <registry>           sign and attest what publish pushed, by digest
#
# The image is scanned as a tarball before it is pushed. Jib builds are
# reproducible, so the pushed digest must equal the scanned one.
# Results go to .cache/images/<name>/ (sbom.cdx.json, digest).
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

# jib <module> <goal> <image>: containerizes one module of the reactor.
# Tests ran in the gate; here they would only repeat.
jib() {
  # Full coordinates: the goal also visits modules that do not inherit platform-parent.
  local version
  version=$(sed -n 's#.*<jib-maven-plugin.version>\(.*\)</jib.*#\1#p' parent/platform-parent/pom.xml)
  ./mvnw -B -ntp -q package "com.google.cloud.tools:jib-maven-plugin:$version:$2" -pl "$1" -am -DskipTests \
    "-Djib.containerize=:$(basename "$1")" "-Djib.to.image=$3" "${jib_args[@]}"
}

publish() {
  local registry=$1 tag=$2 module name image scanned pushed
  jib_args=()
  if [[ $registry == localhost:* ]]; then jib_args=(-DallowInsecureRegistries=true -DsendCredentialsOverHttp=false); fi
  while read -r module name; do
    image="$registry/$name:$tag"
    mkdir -p "$out/$name"
    echo "==> $name: build and scan"
    jib "$module" buildTar "$image"
    scanned=$(cat "$module/target/jib-image.digest")
    trivy image --quiet --input "$module/target/jib-image.tar" --scanners vuln,secret \
      --severity HIGH,CRITICAL --ignore-unfixed --skip-version-check --exit-code 1
    syft scan --quiet "docker-archive:$module/target/jib-image.tar" -o "cyclonedx-json=$out/$name/sbom.cdx.json"
    echo "==> $name: push $image"
    jib "$module" build "$image"
    pushed=$(cat "$module/target/jib-image.digest")
    if [[ $pushed != "$scanned" ]]; then
      echo "pushed digest $pushed is not the scanned one $scanned" >&2
      exit 1
    fi
    echo "$pushed" >"$out/$name/digest"
    echo "$image@$pushed"
  done < <(list)
}

sign() {
  local registry=$1 module name ref
  while read -r module name; do
    ref="$registry/$name@$(cat "$out/$name/digest")"
    echo "==> $name: sign and attest $ref"
    cosign sign --yes "$ref"
    cosign attest --yes --type cyclonedx --predicate "$out/$name/sbom.cdx.json" "$ref"
  done < <(list)
}

case ${1:-} in
  list) list ;;
  publish) publish "${2:?registry}" "${3:?tag}" ;;
  sign) sign "${2:?registry}" ;;
  *) sed -n '2,8p' "$0" >&2; exit 2 ;;
esac
