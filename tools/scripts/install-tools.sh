#!/usr/bin/env bash
# Installs the repository tooling at the versions pinned in tools/versions.env.
# Everything goes under one directory (no sudo, no global installs):
#   VIVARA_TOOLS_DIR (default: ~/.local/share/vivara-tools)
# Needs: python3 (with venv), npm, curl, tar, sha256sum or shasum.
# In GitHub Actions the bin directory is added to GITHUB_PATH automatically.
set -euo pipefail

repo_root=$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)
# shellcheck source=../versions.env
source "$repo_root/tools/versions.env"

tools_dir=${VIVARA_TOOLS_DIR:-$HOME/.local/share/vivara-tools}
bin_dir="$tools_dir/bin"
only=${1:-all}   # all | gitleaks

mkdir -p "$bin_dir"

log() { printf '==> %s\n' "$*"; }

sha256() {
  if command -v sha256sum >/dev/null; then sha256sum "$1" | cut -d' ' -f1
  else shasum -a 256 "$1" | cut -d' ' -f1; fi
}

platform() {
  local os arch
  os=$(uname -s | tr '[:upper:]' '[:lower:]')
  case $(uname -m) in
    x86_64 | amd64) arch=x64 ;;
    aarch64 | arm64) arch=arm64 ;;
    *) echo "unsupported architecture: $(uname -m)" >&2; exit 1 ;;
  esac
  echo "${os}_${arch}"
}

install_python_tools() {
  log "shellcheck $SHELLCHECK_PY_VERSION, actionlint $ACTIONLINT_PY_VERSION (Python venv)"
  python3 -m venv "$tools_dir/venv"
  "$tools_dir/venv/bin/pip" install --quiet --disable-pip-version-check \
    "shellcheck-py==$SHELLCHECK_PY_VERSION" "actionlint-py==$ACTIONLINT_PY_VERSION"
  ln -sf "$tools_dir/venv/bin/shellcheck" "$bin_dir/shellcheck"
  ln -sf "$tools_dir/venv/bin/actionlint" "$bin_dir/actionlint"
}

install_node_tools() {
  log "task $TASK_VERSION, lefthook $LEFTHOOK_VERSION, bats $BATS_VERSION (npm)"
  npm install --silent --no-audit --no-fund --prefix "$tools_dir/node" \
    "@go-task/cli@$TASK_VERSION" "lefthook@$LEFTHOOK_VERSION" "bats@$BATS_VERSION" >/dev/null
  local tool
  for tool in task lefthook bats; do
    ln -sf "$tools_dir/node/node_modules/.bin/$tool" "$bin_dir/$tool"
  done
}

install_gitleaks() {
  log "gitleaks $GITLEAKS_VERSION (GitHub release, checksum verified)"
  local version=$GITLEAKS_VERSION tmp base archive
  tmp=$(mktemp -d)
  trap 'rm -rf "$tmp"' RETURN
  base="https://github.com/gitleaks/gitleaks/releases/download/v$version"
  archive="gitleaks_${version}_$(platform).tar.gz"
  curl -fsSL -o "$tmp/$archive" "$base/$archive"
  curl -fsSL -o "$tmp/checksums.txt" "$base/gitleaks_${version}_checksums.txt"
  local expected actual
  expected=$(grep " $archive\$" "$tmp/checksums.txt" | cut -d' ' -f1)
  actual=$(sha256 "$tmp/$archive")
  if [[ -z $expected || $expected != "$actual" ]]; then
    echo "checksum mismatch for $archive" >&2
    exit 1
  fi
  tar -xzf "$tmp/$archive" -C "$tmp" gitleaks
  install -m 0755 "$tmp/gitleaks" "$bin_dir/gitleaks"
}

case $only in
  all) install_python_tools; install_node_tools; install_gitleaks ;;
  gitleaks) install_gitleaks ;;
  *) echo "usage: $0 [all|gitleaks]" >&2; exit 2 ;;
esac

if [[ -n ${GITHUB_PATH:-} ]]; then
  echo "$bin_dir" >>"$GITHUB_PATH"
fi
log "done. Add to PATH if needed: export PATH=\"$bin_dir:\$PATH\""
