#!/usr/bin/env bats
# Image pipeline (step 1.14): image.sh against a fake repository and fake tools.

setup() {
  root="$BATS_TEST_DIRNAME/../.."
  repo="$BATS_TEST_TMPDIR/repo"
  export CALLS="$BATS_TEST_TMPDIR/calls"
  mkdir -p "$repo/tools/scripts" "$repo/services/food/target" "$repo/libs/kernel" "$repo/parent/platform-parent" "$BATS_TEST_TMPDIR/bin"
  cp "$root/tools/scripts/image.sh" "$repo/tools/scripts/"
  printf '<modules>\n<module>libs/kernel</module>\n<module>services/food</module>\n</modules>\n' >"$repo/pom.xml"
  echo '<jib-maven-plugin.version>9.9</jib-maven-plugin.version>' >"$repo/parent/platform-parent/pom.xml"
  echo '<project/>' >"$repo/libs/kernel/pom.xml"
  echo '<image.name>food</image.name>' >"$repo/services/food/pom.xml"
  # The fake Maven writes the digest Jib would: PUSHED for a push, else sha256:a.
  cat >"$repo/mvnw" <<'M'
#!/usr/bin/env bash
echo "mvnw $*" >>"$CALLS"
if [[ $* == *:9.9:build\ * ]]; then echo "${PUSHED:-sha256:a}"; else echo sha256:a; fi >services/food/target/jib-image.digest
M
  for tool in trivy syft cosign; do
    printf '#!/usr/bin/env bash\necho "%s $*" >>"$CALLS"\nexit "${%s_EXIT:-0}"\n' "$tool" "${tool^^}" >"$BATS_TEST_TMPDIR/bin/$tool"
  done
  chmod +x "$repo/mvnw" "$BATS_TEST_TMPDIR"/bin/*
  PATH="$BATS_TEST_TMPDIR/bin:$PATH"
}

@test "only modules with an image name are images" {
  run "$repo/tools/scripts/image.sh" list
  [ "$output" = "services/food food" ]
}

@test "publish scans before it pushes and records the pushed digest" {
  run "$repo/tools/scripts/image.sh" publish ghcr.io/x sha-1
  [ "$status" -eq 0 ]
  [ "$(cut -d' ' -f1 "$CALLS" | xargs)" = "mvnw trivy syft mvnw" ]
  grep -q ':9.9:build .*-Djib.to.image=ghcr.io/x/food:sha-1' "$CALLS"
  [ "$(cat "$repo/.cache/images/food/digest")" = "sha256:a" ]
}

@test "a vulnerable image is not pushed" {
  TRIVY_EXIT=1 run "$repo/tools/scripts/image.sh" publish ghcr.io/x sha-1
  [ "$status" -ne 0 ]
  ! grep -q ':9.9:build ' "$CALLS"
}

@test "publish fails when the pushed image is not the scanned one" {
  PUSHED=sha256:b run "$repo/tools/scripts/image.sh" publish ghcr.io/x sha-1
  [ "$status" -ne 0 ]
  [ ! -e "$repo/.cache/images/food/digest" ]
}

@test "sign signs and attests by digest, never by tag" {
  "$repo/tools/scripts/image.sh" publish ghcr.io/x sha-1
  run "$repo/tools/scripts/image.sh" sign ghcr.io/x
  [ "$status" -eq 0 ]
  grep -q 'cosign sign --yes ghcr.io/x/food@sha256:a' "$CALLS"
  grep -q 'cosign attest .*ghcr.io/x/food@sha256:a' "$CALLS"
}

@test "the base image is pinned by digest and the user is not root" {
  parent="$root/parent/platform-parent/pom.xml"
  grep -qE '<image.base>[^<]+@sha256:[a-f0-9]{64}</image.base>' "$parent"
  grep -q '<user>65532:65532</user>' "$parent"
}
