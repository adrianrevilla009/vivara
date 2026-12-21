#!/usr/bin/env bash
# Stop hook: before Claude declares work done, run `task gate` if the branch
# has changes compared with main. Exit 2 refuses to stop and shows the failure.
set -uo pipefail

input=$(cat)
# Do not loop: if Claude is already continuing because of this hook, let it stop.
[[ $(jq -r '.stop_hook_active // false' <<<"$input") == true ]] && exit 0

cd "${CLAUDE_PROJECT_DIR:-.}" || exit 0
base=$(git merge-base HEAD origin/main 2>/dev/null) || exit 0
if git diff --quiet "$base" && [[ -z $(git status --porcelain) ]]; then
  exit 0
fi

if ! output=$(task gate 2>&1); then
  echo "task gate failed; fix it before finishing:" >&2
  tail -n 40 <<<"$output" >&2
  exit 2
fi
exit 0
