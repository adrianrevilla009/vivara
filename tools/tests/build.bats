#!/usr/bin/env bats
# Guards for the Maven build wiring (step 1.1).

setup() {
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

@test "every module inherits platform-parent or is a build POM" {
  while read -r pom; do
    grep -q '<artifactId>platform-parent</artifactId>' "$pom" ||
      { echo "does not inherit platform-parent: $pom"; return 1; }
  done < <(find "$root/libs" "$root/services" -name pom.xml -not -path '*/target/*' 2>/dev/null)
}
