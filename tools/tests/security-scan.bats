#!/usr/bin/env bats
# Dependency scan and update guards (step 1.12). Uses the real Trivy.

setup() {
  # The fixtures need no parent or transitive POMs, so skip Maven Central.
  export TRIVY_OFFLINE_SCAN=true
  root="$BATS_TEST_DIRNAME/../.."
  scan="$root/tools/scripts/scan-dependencies.sh"
  project="$BATS_TEST_TMPDIR/project"
  mkdir -p "$project"
}

# pom <group> <artifact> <version>: a project with one dependency.
pom() {
  cat >"$project/pom.xml" <<P
<project xmlns="http://maven.apache.org/POM/4.0.0">
  <modelVersion>4.0.0</modelVersion>
  <groupId>test</groupId><artifactId>fixture</artifactId><version>1</version>
  <dependencies><dependency>
    <groupId>$1</groupId><artifactId>$2</artifactId><version>$3</version>
  </dependency></dependencies>
</project>
P
}

@test "the scan fails on a dependency with a critical vulnerability" {
  pom org.apache.logging.log4j log4j-core 2.14.1
  run "$scan" "$project"
  [ "$status" -eq 1 ]
  [[ $output == *"CVE-2021-44228"* ]]
}

@test "the scan passes on a dependency without vulnerabilities" {
  pom org.jetbrains annotations 26.0.2
  run "$scan" "$project"
  [ "$status" -eq 0 ]
}

@test "task gate runs the dependency scan" {
  run task --taskfile "$root/Taskfile.yml" --dry gate
  [ "$status" -eq 0 ]
  [[ $output == *"scan-dependencies.sh"* ]]
}

@test "every tool pin is updated by Renovate or is a runtime changed by hand" {
  manual=" GIT JAVA NODE PYTHON MAVEN DOCKER "
  previous=""
  while IFS= read -r line; do
    if [[ $line =~ ^([A-Z0-9_]+)_VERSION= ]]; then
      name=${BASH_REMATCH[1]}
      [[ $manual == *" $name "* || $previous == "# renovate: datasource="*" depName="* ]] ||
        { echo "no renovate annotation: $name"; return 1; }
    fi
    previous=$line
  done <"$root/tools/versions.env"
}
