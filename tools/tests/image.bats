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
  cat >"$repo/mvnw" <<'M'
#!/usr/bin/env bash
echo "mvnw $*" >>"$CALLS"
echo tarball >services/food/target/jib-image.tar
M
  for tool in trivy syft cosign crane; do
    printf '#!/usr/bin/env bash\necho "%s $*" >>"$CALLS"\nexit "${%s_EXIT:-0}"\n' "$tool" "${tool^^}" >"$BATS_TEST_TMPDIR/bin/$tool"
  done
  # Like the real one, crane prints the reference it pushed.
  echo 'echo "$3@sha256:a"' | sed -i '/^exit/{
r /dev/stdin
d
}' "$BATS_TEST_TMPDIR/bin/crane"
  chmod +x "$repo/mvnw" "$BATS_TEST_TMPDIR"/bin/*
  PATH="$BATS_TEST_TMPDIR/bin:$PATH"
  image="$repo/tools/scripts/image.sh"
}

@test "only modules with an image name are images" {
  run "$image" list
  [ "$output" = "services/food food" ]
}

@test "the web app is built by Vite and Docker, scanned like the rest" {
  mkdir -p "$repo/web" && touch "$repo/web/Dockerfile"
  for tool in npm docker; do
    printf '#!/usr/bin/env bash\necho "%s $*" >>"$CALLS"\nif [[ $1 == save ]]; then touch "$4"; fi\n' "$tool" >"$BATS_TEST_TMPDIR/bin/$tool"
    chmod +x "$BATS_TEST_TMPDIR/bin/$tool"
  done
  run "$image" build
  [ "$status" -eq 0 ]
  grep -q '^npm ci' "$CALLS"
  grep -q '^docker build .*--tag web web$' "$CALLS"
  grep -q 'trivy .*--exit-code 1 --input .cache/images/web/image.tar' "$CALLS"
}

@test "build scans the tarball it hands over and never touches a registry" {
  run "$image" build
  [ "$status" -eq 0 ]
  [ "$(cut -d' ' -f1 "$CALLS" | xargs)" = "mvnw trivy syft" ]
  grep -q 'jib-maven-plugin:9.9:buildTar -pl services/food -am' "$CALLS"
  grep -q 'trivy .*--exit-code 1 --input .cache/images/food/image.tar' "$CALLS"
  [ -f "$repo/.cache/images/food/image.tar" ]
}

@test "build fails on a vulnerable image" {
  TRIVY_EXIT=1 run "$image" build
  [ "$status" -ne 0 ]
}

@test "push sends the scanned tarball without Maven and records the digest" {
  "$image" build && : >"$CALLS"
  run "$image" push ghcr.io/x sha-1
  [ "$status" -eq 0 ]
  [ "$(cat "$CALLS")" = "crane push .cache/images/food//image.tar ghcr.io/x/food:sha-1" ]
  [ "$(cat "$repo/.cache/images/food/digest")" = "sha256:a" ]
}

@test "rescan scans the published image and fails on a finding" {
  run "$image" rescan ghcr.io/x
  [ "$status" -eq 0 ]
  grep -q 'trivy .*--exit-code 1 ghcr.io/x/food:main' "$CALLS"
  TRIVY_EXIT=1 run "$image" rescan ghcr.io/x
  [ "$status" -ne 0 ]
}

@test "sign signs and attests by digest, never by tag" {
  "$image" build && "$image" push ghcr.io/x sha-1
  run "$image" sign ghcr.io/x
  [ "$status" -eq 0 ]
  grep -q 'cosign sign --yes ghcr.io/x/food@sha256:a' "$CALLS"
  grep -q 'cosign attest .*ghcr.io/x/food@sha256:a' "$CALLS"
}

@test "the main tag moves only after the image is signed" {
  "$image" build && "$image" push ghcr.io/x sha-1
  COSIGN_EXIT=1 run "$image" sign ghcr.io/x
  [ "$status" -ne 0 ]
  ! grep -q 'crane tag' "$CALLS"
  "$image" sign ghcr.io/x
  [ "$(tail -n 1 "$CALLS")" = "crane tag ghcr.io/x/food@sha256:a main" ]
}

@test "the base image is pinned by digest and the user is not root" {
  parent="$root/parent/platform-parent/pom.xml"
  grep -qE '<image.base>[^<]+@sha256:[a-f0-9]{64}</image.base>' "$parent"
  grep -q '<user>65532:65532</user>' "$parent"
}
