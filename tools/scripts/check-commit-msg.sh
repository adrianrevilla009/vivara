#!/usr/bin/env bash
# Validates a commit message header against Conventional Commits.
# Usage:
#   check-commit-msg.sh <file>            (git commit-msg hook)
#   check-commit-msg.sh --message "<msg>"  (CI, for pull-request titles)
set -euo pipefail

readonly TYPES="build|chore|ci|docs|feat|fix|perf|refactor|revert|style|test"
readonly MAX_HEADER=100

usage() {
  echo "usage: $0 <commit-msg-file> | --message <text>" >&2
  exit 2
}

[[ $# -ge 1 ]] || usage
if [[ $1 == "--message" ]]; then
  [[ $# -eq 2 ]] || usage
  message=$2
else
  [[ -f $1 ]] || { echo "error: file not found: $1" >&2; exit 2; }
  message=$(<"$1")
fi

# First line that is not a git comment.
header=$(printf '%s\n' "$message" | grep -v '^#' | head -n 1 || true)

# Messages that git itself generates are allowed.
if [[ $header =~ ^(Merge|Revert\ \") || $header =~ ^(fixup|squash|amend)!\  ]]; then
  exit 0
fi

pattern="^($TYPES)(\([a-z0-9][a-z0-9._-]*(,[a-z0-9][a-z0-9._-]*)*\))?!?: [^ ].*$"
if [[ ! $header =~ $pattern ]]; then
  cat >&2 <<MSG
error: commit message does not follow Conventional Commits:
  "$header"
expected: <type>(<scope>)?: <description>
  types: ${TYPES//|/, }
  scope: lower-case service or library name, for example feat(booking): ...
MSG
  exit 1
fi

if (( ${#header} > MAX_HEADER )); then
  echo "error: header is ${#header} characters, the limit is $MAX_HEADER" >&2
  exit 1
fi
