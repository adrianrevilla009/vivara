#!/usr/bin/env bats
# The alert rules of the cluster fire when they should, and only then (step 4.4).

@test "alerts fire for dead letters, unread events and failed messages" {
  root="$BATS_TEST_DIRNAME/../.."
  yq .spec "$root/deploy/components/prometheus-stack/manifests/alerts.yaml" >"$BATS_TEST_TMPDIR/alerts-rules.yaml"
  cp "$BATS_TEST_DIRNAME/alerts.yaml" "$BATS_TEST_TMPDIR/"
  promtool check rules "$BATS_TEST_TMPDIR/alerts-rules.yaml"
  promtool test rules "$BATS_TEST_TMPDIR/alerts.yaml"
}
