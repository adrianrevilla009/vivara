#!/usr/bin/env bash
# Prints the Maven modules a change touches, for `task build` in CI:
#   all                   a shared input changed (parents, wrapper, tooling)
#   none                  nothing Maven builds changed
#   libs/a,services/b     only these modules changed
# Usage: affected.sh <base-ref>        compares <base-ref>...HEAD
#        affected.sh --stdin           reads changed paths, one per line
# When in doubt it prints `all`: building too much is safe, too little is not.
set -euo pipefail

repo_root=$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)
root_pom=${VIVARA_ROOT_POM:-$repo_root/pom.xml}

case ${1:-} in
  "") echo "usage: $0 <base-ref> | --stdin" >&2; exit 2 ;;
  --stdin) paths=$(cat) ;;
  # --no-renames lists both sides of a move, so the old module is built too.
  *) paths=$(git -C "$repo_root" diff --no-renames --name-only "$1...HEAD") ;;
esac

mapfile -t modules < <(sed -n 's#.*<module>\(.*\)</module>.*#\1#p' "$root_pom")

# module_of <path>: the deepest module that contains the path, if any.
module_of() {
  local module best=""
  for module in "${modules[@]}"; do
    [[ $1 == "$module"/* && ${#module} -gt ${#best} ]] && best=$module
  done
  echo "$best"
}

affected=()
while IFS= read -r path; do
  [[ -n $path ]] || continue
  case $path in
    # Markdown never reaches a build.
    *.md) continue ;;
    pom.xml | parent/* | mvnw | mvnw.cmd | .mvn/* | config/* | .editorconfig | \
      Taskfile.yml | tools/versions.env | tools/scripts/affected.sh | \
      .github/workflows/pr-check.yml) echo all; exit 0 ;;
    libs/* | services/*)
      module=$(module_of "$path")
      # A path outside every known module, for example a removed one.
      [[ -n $module ]] || { echo all; exit 0; }
      affected+=("$module") ;;
  esac
done <<<"$paths"

if ((${#affected[@]} == 0)); then
  echo none
else
  printf '%s\n' "${affected[@]}" | sort -u | paste -sd, -
fi
