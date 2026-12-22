#!/usr/bin/env bats
# Guards for the Maven build wiring (step 1.1).

setup() {
  # CI sets MODULES for the gate itself; these tests check the default.
  unset MODULES
  root="$BATS_TEST_DIRNAME/../.."
}

@test "task gate runs the Maven build" {
  run task --taskfile "$root/Taskfile.yml" --dry gate
  [ "$status" -eq 0 ]
  [[ $output == *"./mvnw -B -ntp verify"* ]]
}

@test "the Maven Wrapper pins the Maven version from tools/versions.env" {
  # shellcheck source=/dev/null
  source <(grep -E '^MAVEN_VERSION=' "$root/tools/versions.env")
  grep -q "apache-maven-$MAVEN_VERSION-bin.zip" "$root/.mvn/wrapper/maven-wrapper.properties"
  grep -q '^distributionSha256Sum=' "$root/.mvn/wrapper/maven-wrapper.properties"
}

@test "the enforcer pins the same Maven and Java versions as tools/versions.env" {
  # shellcheck source=/dev/null
  source <(grep -E '^(MAVEN|JAVA)_VERSION=' "$root/tools/versions.env")
  parent="$root/parent/platform-parent/pom.xml"
  grep -q "<version>\[$MAVEN_VERSION,)</version>" "$parent"
  grep -q "<java.version>$JAVA_VERSION</java.version>" "$parent"
}

@test "every lib and service module inherits platform-parent and is in the reactor" {
  while read -r pom; do
    dir=${pom%/pom.xml}
    rel=${dir#"$root"/}
    grep -q '<artifactId>platform-parent</artifactId>' "$pom" ||
      { echo "does not inherit platform-parent: $rel"; return 1; }
    grep -q "<module>$rel</module>" "$root/pom.xml" ||
      { echo "missing from the root pom.xml modules: $rel"; return 1; }
  done < <(find "$root/libs" "$root/services" -name pom.xml -not -path '*/target/*' 2>/dev/null)
}

@test "every service has its five modules, contracts and documents" {
  for dir in "$root"/services/*/; do
    name=$(basename "$dir")
    for path in "$dir"/{domain,application,adapters-in,adapters-out,bootstrap}/pom.xml \
      "$dir"/README.md "$dir"/docs/{architecture,events,runbook}.md "$root/contracts/openapi/$name/v1.yaml"; do
      [ -f "$path" ] || { echo "missing: ${path#"$root"/}"; return 1; }
    done
  done
}

@test "jar modules fail when they have no tests, so the coverage check cannot be skipped" {
  grep -q '<failIfNoTests>true</failIfNoTests>' "$root/parent/platform-parent/pom.xml"
}

@test "a release refuses a snapshot or malformed version" {
  for version in 1.0.0-SNAPSHOT 1.0 v1.0.0 "1.0.0;id"; do
    run "$root/tools/scripts/release-libs.sh" "$version" local::file:///dev/null
    [ "$status" -eq 2 ] || { echo "accepted $version"; return 1; }
  done
}

@test "mutation tests use the pinned PIT version and a minimum score" {
  run task --taskfile "$root/Taskfile.yml" --dry mutation
  [[ $output =~ pitest-maven:[0-9.]+:mutationCoverage ]]
  grep -q '<mutationThreshold>${mutation.score.minimum}</mutationThreshold>' "$root/parent/platform-parent/pom.xml"
  grep -q '<mutation.score.minimum>70</mutation.score.minimum>' "$root/parent/platform-parent/pom.xml"
}
