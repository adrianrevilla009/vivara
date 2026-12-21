#!/usr/bin/env bats
# Guards for Claude Code: the deny list and the Bash guard hook.

setup() {
  root="$BATS_TEST_DIRNAME/../.."
  settings="$root/.claude/settings.json"
  guard="$root/.claude/hooks/guard-bash.sh"
}

guard_cmd() {
  run bash -c 'jq -n --arg c "$1" "{tool_input:{command:\$c}}" | "$0"' "$guard" "$1"
}
blocked() { guard_cmd "$1"; [ "$status" -eq 2 ]; }
allowed() { guard_cmd "$1"; [ "$status" -eq 0 ]; }

@test "settings.json is valid JSON" {
  jq empty "$settings"
}

@test "deny list covers the guardrails from the plan" {
  for rule in "Bash(terraform apply:*)" "Bash(terraform destroy:*)" \
    "Bash(git push --force:*)" "Bash(git push -f:*)" \
    "Bash(kubectl config use-context:*)" "Read(./.env)" "Read(./secrets/**)"; do
    jq -e --arg r "$rule" '.permissions.deny | index($r)' "$settings" >/dev/null ||
      { echo "missing deny rule: $rule"; return 1; }
  done
}

@test "every hook script referenced in settings exists and is executable" {
  for path in $(jq -r '.. | .command? // empty' "$settings" | sed 's#"$CLAUDE_PROJECT_DIR"/##'); do
    [ -x "$root/$path" ] || { echo "not executable: $path"; return 1; }
  done
}

@test "guard blocks terraform apply and destroy, also inside a chain" {
  blocked "terraform apply"
  blocked "cd infra && terraform destroy -auto-approve"
  blocked "tofu apply"
}

@test "guard blocks force pushes" {
  blocked "git push --force origin main"
  blocked "git push -f"
  blocked "git push origin +main"
}

@test "guard blocks non-local kubectl contexts" {
  blocked "kubectl --context aks-prod get pods"
  blocked "kubectl config use-context aks-prod"
}

@test "guard blocks setting ANTHROPIC_API_KEY and reading secret files" {
  blocked "export ANTHROPIC_API_KEY=sk-test"
  blocked "cat .env"
  blocked "cat secrets/stripe.txt"
  blocked "head -n 3 config/.env.local"
}

@test "guard allows ordinary commands" {
  allowed "task gate"
  allowed "git push -u origin feat/doctor"
  allowed "kubectl --context k3d-vivara get pods"
  allowed "terraform validate"
  allowed "cat .env.example"
}
