#!/usr/bin/env bash
# PostToolUse hook: formats the file Claude just edited, with the formatter
# for its type when that formatter is installed (ktlint and prettier arrive
# with the Kotlin and web builds in phase 1). Never blocks the edit.
set -uo pipefail

file=$(jq -r '.tool_input.file_path // ""')
[[ -f $file ]] || exit 0

case $file in
  *.kt | *.kts) command -v ktlint >/dev/null && ktlint --format "$file" >/dev/null 2>&1 ;;
  *.ts | *.tsx | *.js | *.json | *.css) command -v npx >/dev/null && [[ -f web/package.json ]] &&
    (cd web && npx --no-install prettier --write "$file" >/dev/null 2>&1) ;;
  *.tf) command -v terraform >/dev/null && terraform fmt "$file" >/dev/null 2>&1 ;;
esac
exit 0
