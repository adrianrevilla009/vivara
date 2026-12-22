#!/usr/bin/env bash
# Builds, tests and publishes the parent POMs and shared libraries.
# Usage: release-libs.sh <version> <repository-id::url>
# It rewrites the version in every pom.xml of the working tree and commits
# nothing, so run it in a throwaway checkout (the release workflow does).
set -euo pipefail

version=${1:?version, for example 0.2.0}
repository=${2:?repository, for example github::https://maven.pkg.github.com/owner/repo}
[[ $version =~ ^[0-9]+\.[0-9]+\.[0-9]+(-[0-9A-Za-z.]+)?$ && $version != *SNAPSHOT* ]] ||
  { echo "not a release version: $version" >&2; exit 2; }

cd "$(dirname "${BASH_SOURCE[0]}")/../.."
current=$(sed -n 's#.*<version>\(.*-SNAPSHOT\)</version>.*#\1#p' pom.xml | head -n 1)
[[ -n $current ]] || { echo "the root POM has no SNAPSHOT version" >&2; exit 1; }
git ls-files -z -- '*pom.xml' | xargs -0 sed -i "s#<version>$current</version>#<version>$version</version>#"

modules=$(sed -n 's#.*<module>\(\(parent\|libs\)/.*\)</module>.*#\1#p' pom.xml | paste -sd, -)
./mvnw -B -ntp deploy -pl "$modules" "-DaltDeploymentRepository=$repository"
