#!/usr/bin/env bash
# Prints the Maven modules a change touches, for `task build` in CI:
#   all                   a shared input changed (parents, wrapper, tooling)
#   none                  nothing Maven builds changed
#   libs/a,services/b     these modules changed or depend on one that did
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
  *) paths=$(git -C "$repo_root" -c core.quotePath=false diff --no-renames --name-only "$1...HEAD") ;;
esac

mapfile -t modules < <(sed -n 's#.*<module>\(.*\)</module>.*#\1#p' "$root_pom")
root=$(dirname "$root_pom")

# module_of <path>: the deepest module that contains the path, if any.
module_of() {
  local module best=""
  for module in "${modules[@]}"; do
    [[ $1 == "$module"/* && ${#module} -gt ${#best} ]] && best=$module
  done
  echo "$best"
}

# artifacts <module>: the artifact ids in its POM without the parent block,
# so the first one is its own and the rest are its dependencies and plugins.
artifacts() {
  sed '/<parent>/,/<\/parent>/d' "$root/$1/pom.xml" | sed -n 's#.*<artifactId>\(.*\)</artifactId>.*#\1#p'
}

declare -A affected=()
while IFS= read -r path; do
  [[ -n $path ]] || continue
  case $path in
    # Checked by other parts of the gate, or never reaching a build.
    *.md | docs/* | deploy/* | tests/* | web/* | infra/* | .claude/* | .gitignore | .gitattributes | \
      LICENSE | lefthook.yml | renovate.json | tools/tests/* | .github/CODEOWNERS) continue ;;
    .github/workflows/pr-check.yml | tools/scripts/affected.sh) echo all; exit 0 ;;
    .github/* | tools/scripts/*) continue ;;
  esac
  module=$(module_of "$path")
  # Anything unknown, such as a POM, the wrapper, a pin or a removed module.
  [[ -n $module ]] || { echo all; exit 0; }
  [[ $module == parent/* ]] && { echo all; exit 0; }
  affected[$module]=1
done <<<"$paths"

((${#affected[@]} > 0)) || { echo none; exit 0; }

# Add dependants until nothing changes. Maven's -amd is not enough: with -am it
# leaves out the other dependencies of a dependant.
changed=1
while ((changed)); do
  changed=0
  for module in "${!affected[@]}"; do
    own=$(artifacts "$module" | head -n 1)
    for other in "${modules[@]}"; do
      [[ -z ${affected[$other]:-} ]] || continue
      if artifacts "$other" | tail -n +2 | grep -xF -- "$own" >/dev/null; then
        affected[$other]=1
        changed=1
      fi
    done
  done
done
printf '%s\n' "${!affected[@]}" | sort | paste -sd, -
