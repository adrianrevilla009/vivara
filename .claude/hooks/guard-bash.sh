#!/usr/bin/env bash
# PreToolUse hook: blocks shell commands the project never allows.
# Reads the hook JSON on stdin; exit 2 blocks the call and shows stderr to Claude.
set -euo pipefail

command=$(jq -r '.tool_input.command // ""')

block() {
  echo "Blocked by .claude/hooks/guard-bash.sh: $1" >&2
  exit 2
}

# Patterns are matched anywhere in the command, so chains like `a && b` are covered.
[[ $command =~ (terraform|tofu)[[:space:]]+(apply|destroy) ]] &&
  block "terraform apply/destroy is never run; Azure is validate-only (see CLAUDE.md)."
[[ $command =~ git[[:space:]]+push.*(--force|[[:space:]]-f([[:space:]]|$)|\+[A-Za-z0-9_./-]+) ]] &&
  block "force pushes are not allowed."
[[ $command =~ kubectl.*--context[=[:space:]]+([^[:space:]]+) && ${BASH_REMATCH[1]} != k3d-* ]] &&
  block "kubectl may only target local k3d contexts."
[[ $command =~ kubectl[[:space:]]+config[[:space:]]+use-context ]] &&
  block "switching kubectl context is not allowed; pass --context k3d-vivara."
[[ $command =~ ANTHROPIC_API_KEY= ]] &&
  block "ANTHROPIC_API_KEY must never be set; it would bill API usage."
[[ $command =~ (cat|less|more|head|tail|cp|base64)[[:space:]](.*[/[:space:]])?(\.env(\.(local|dev|test|prod))?([[:space:]]|$)|secrets/) ]] &&
  block "secret files are not read by Claude."

exit 0
