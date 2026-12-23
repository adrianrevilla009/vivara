#!/usr/bin/env bash
# Installs the repository tooling at the versions pinned in tools/versions.env.
# Everything goes under one directory (no sudo, no global installs):
#   VIVARA_TOOLS_DIR (default: ~/.local/share/vivara-tools)
# Needs: python3 (with venv), npm, curl, tar, sha256sum or shasum.
# `install-tools.sh cluster` installs k3d, kubectl, helm, kubeconform, yq and promtool.
# `install-tools.sh image` installs cosign, syft and crane.
# `install-tools.sh iac` installs terraform and tflint (needs unzip).
# In GitHub Actions the bin directory is added to GITHUB_PATH automatically.
set -euo pipefail

repo_root=$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)
# shellcheck source=../versions.env
source "$repo_root/tools/versions.env"

tools_dir=${VIVARA_TOOLS_DIR:-$HOME/.local/share/vivara-tools}
bin_dir="$tools_dir/bin"
only=${1:-all}   # all | gitleaks | trivy | image | iac | cluster | k6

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

# Go-style architecture name (amd64, arm64) used by the cluster tools.
goarch() {
  case $(uname -m) in
    x86_64 | amd64) echo amd64 ;;
    aarch64 | arm64) echo arm64 ;;
    *) echo "unsupported architecture: $(uname -m)" >&2; exit 1 ;;
  esac
}

# verify <file> <expected sha256>
verify() {
  local actual
  actual=$(sha256 "$1")
  if [[ -z $2 || $2 != "$actual" ]]; then
    echo "checksum mismatch for $(basename "$1")" >&2
    exit 1
  fi
}

install_cluster_tools() {
  local os arch tmp
  os=$(uname -s | tr '[:upper:]' '[:lower:]')
  arch=$(goarch)
  tmp=$(mktemp -d)
  trap 'rm -rf "$tmp"' RETURN

  log "kubectl $KUBECTL_VERSION (dl.k8s.io, checksum verified)"
  local k8s="https://dl.k8s.io/release/v$KUBECTL_VERSION/bin/$os/$arch/kubectl"
  curl -fsSL -o "$tmp/kubectl" "$k8s"
  verify "$tmp/kubectl" "$(curl -fsSL "$k8s.sha256")"
  install -m 0755 "$tmp/kubectl" "$bin_dir/kubectl"

  log "k3d $K3D_VERSION (GitHub release, checksum verified)"
  local k3d="https://github.com/k3d-io/k3d/releases/download/v$K3D_VERSION"
  curl -fsSL -o "$tmp/k3d" "$k3d/k3d-$os-$arch"
  verify "$tmp/k3d" "$(curl -fsSL "$k3d/checksums.txt" | grep " _dist/k3d-$os-$arch\$" | cut -d' ' -f1)"
  install -m 0755 "$tmp/k3d" "$bin_dir/k3d"

  log "helm $HELM_VERSION (get.helm.sh, checksum verified)"
  local helm="https://get.helm.sh/helm-v$HELM_VERSION-$os-$arch.tar.gz"
  curl -fsSL -o "$tmp/helm.tgz" "$helm"
  verify "$tmp/helm.tgz" "$(curl -fsSL "$helm.sha256sum" | cut -d' ' -f1)"
  tar -xzf "$tmp/helm.tgz" -C "$tmp" "$os-$arch/helm"
  install -m 0755 "$tmp/$os-$arch/helm" "$bin_dir/helm"

  log "kubeconform $KUBECONFORM_VERSION (GitHub release, checksum verified)"
  local kc="https://github.com/yannh/kubeconform/releases/download/v$KUBECONFORM_VERSION"
  curl -fsSL -o "$tmp/kubeconform.tgz" "$kc/kubeconform-$os-$arch.tar.gz"
  verify "$tmp/kubeconform.tgz" \
    "$(curl -fsSL "$kc/CHECKSUMS" | grep "  kubeconform-$os-$arch.tar.gz\$" | cut -d' ' -f1)"
  tar -xzf "$tmp/kubeconform.tgz" -C "$tmp" kubeconform
  install -m 0755 "$tmp/kubeconform" "$bin_dir/kubeconform"

  log "yq $YQ_VERSION (GitHub release, checksum verified)"
  local yq="https://github.com/mikefarah/yq/releases/download/v$YQ_VERSION"
  curl -fsSL -o "$tmp/yq" "$yq/yq_${os}_$arch"
  verify "$tmp/yq" \
    "$(curl -fsSL "$yq/checksums-bsd" | grep "^SHA256 (yq_${os}_$arch) = " | cut -d' ' -f4)"
  install -m 0755 "$tmp/yq" "$bin_dir/yq"

  log "promtool $PROMETHEUS_VERSION (GitHub release, checksum verified)"
  local prom="https://github.com/prometheus/prometheus/releases/download/v$PROMETHEUS_VERSION"
  local archive="prometheus-$PROMETHEUS_VERSION.$os-$arch"
  curl -fsSL -o "$tmp/prometheus.tgz" "$prom/$archive.tar.gz"
  verify "$tmp/prometheus.tgz" \
    "$(curl -fsSL "$prom/sha256sums.txt" | grep "  $archive.tar.gz\$" | cut -d' ' -f1)"
  tar -xzf "$tmp/prometheus.tgz" -C "$tmp" "$archive/promtool"
  install -m 0755 "$tmp/$archive/promtool" "$bin_dir/promtool"
}

install_trivy() {
  local os arch tmp base archive
  os=$(uname -s | sed 's/Darwin/macOS/')
  arch=$([[ $(goarch) == arm64 ]] && echo ARM64 || echo 64bit)
  log "trivy $TRIVY_VERSION (GitHub release, checksum verified)"
  tmp=$(mktemp -d)
  trap 'rm -rf "$tmp"' RETURN
  base="https://github.com/aquasecurity/trivy/releases/download/v$TRIVY_VERSION"
  archive="trivy_${TRIVY_VERSION}_$os-$arch.tar.gz"
  curl -fsSL -o "$tmp/$archive" "$base/$archive"
  verify "$tmp/$archive" \
    "$(curl -fsSL "$base/trivy_${TRIVY_VERSION}_checksums.txt" | grep " $archive\$" | cut -d' ' -f1)"
  tar -xzf "$tmp/$archive" -C "$tmp" trivy
  install -m 0755 "$tmp/trivy" "$bin_dir/trivy"
}

install_image_tools() {
  local os arch tmp base archive
  os=$(uname -s | tr '[:upper:]' '[:lower:]')
  arch=$(goarch)
  tmp=$(mktemp -d)
  trap 'rm -rf "$tmp"' RETURN

  log "cosign $COSIGN_VERSION (GitHub release, checksum verified)"
  base="https://github.com/sigstore/cosign/releases/download/v$COSIGN_VERSION"
  curl -fsSL -o "$tmp/cosign" "$base/cosign-$os-$arch"
  verify "$tmp/cosign" \
    "$(curl -fsSL "$base/cosign_checksums.txt" | grep "  cosign-$os-$arch\$" | cut -d' ' -f1)"
  install -m 0755 "$tmp/cosign" "$bin_dir/cosign"

  log "syft $SYFT_VERSION (GitHub release, checksum verified)"
  base="https://github.com/anchore/syft/releases/download/v$SYFT_VERSION"
  archive="syft_${SYFT_VERSION}_${os}_$arch.tar.gz"
  curl -fsSL -o "$tmp/$archive" "$base/$archive"
  verify "$tmp/$archive" \
    "$(curl -fsSL "$base/syft_${SYFT_VERSION}_checksums.txt" | grep "  $archive\$" | cut -d' ' -f1)"
  tar -xzf "$tmp/$archive" -C "$tmp" syft
  install -m 0755 "$tmp/syft" "$bin_dir/syft"

  log "crane $CRANE_VERSION (GitHub release, checksum verified)"
  base="https://github.com/google/go-containerregistry/releases/download/v$CRANE_VERSION"
  archive="go-containerregistry_$(uname -s)_${arch/amd64/x86_64}.tar.gz"
  curl -fsSL -o "$tmp/$archive" "$base/$archive"
  verify "$tmp/$archive" \
    "$(curl -fsSL "$base/checksums.txt" | grep "  $archive\$" | cut -d' ' -f1)"
  tar -xzf "$tmp/$archive" -C "$tmp" crane
  install -m 0755 "$tmp/crane" "$bin_dir/crane"
}

install_iac_tools() {
  local os arch tmp base archive
  os=$(uname -s | tr '[:upper:]' '[:lower:]')
  arch=$(goarch)
  tmp=$(mktemp -d)
  trap 'rm -rf "$tmp"' RETURN

  log "terraform $TERRAFORM_VERSION (releases.hashicorp.com, checksum verified)"
  base="https://releases.hashicorp.com/terraform/$TERRAFORM_VERSION"
  archive="terraform_${TERRAFORM_VERSION}_${os}_$arch.zip"
  curl -fsSL -o "$tmp/$archive" "$base/$archive"
  verify "$tmp/$archive" \
    "$(curl -fsSL "$base/terraform_${TERRAFORM_VERSION}_SHA256SUMS" | grep "  $archive\$" | cut -d' ' -f1)"
  unzip -qo "$tmp/$archive" terraform -d "$tmp"
  install -m 0755 "$tmp/terraform" "$bin_dir/terraform"

  log "tflint $TFLINT_VERSION (GitHub release, checksum verified)"
  base="https://github.com/terraform-linters/tflint/releases/download/v$TFLINT_VERSION"
  archive="tflint_${os}_$arch.zip"
  curl -fsSL -o "$tmp/$archive" "$base/$archive"
  verify "$tmp/$archive" \
    "$(curl -fsSL "$base/checksums.txt" | grep "  $archive\$" | cut -d' ' -f1)"
  unzip -qo "$tmp/$archive" tflint -d "$tmp"
  install -m 0755 "$tmp/tflint" "$bin_dir/tflint"
}

install_k6() {
  local os arch tmp base archive
  os=$(uname -s | sed 's/Darwin/macos/; s/Linux/linux/')
  arch=$(goarch)
  tmp=$(mktemp -d)
  trap 'rm -rf "$tmp"' RETURN
  log "k6 $K6_VERSION (GitHub release, checksum verified)"
  base="https://github.com/grafana/k6/releases/download/v$K6_VERSION"
  archive="k6-v$K6_VERSION-$os-$arch.$([[ $os == macos ]] && echo zip || echo tar.gz)"
  curl -fsSL -o "$tmp/$archive" "$base/$archive"
  verify "$tmp/$archive" \
    "$(curl -fsSL "$base/k6-v$K6_VERSION-checksums.txt" | grep "  $archive\$" | cut -d' ' -f1)"
  if [[ $archive == *.zip ]]; then unzip -qo "$tmp/$archive" -d "$tmp"; else tar -xzf "$tmp/$archive" -C "$tmp"; fi
  install -m 0755 "$tmp/k6-v$K6_VERSION-$os-$arch/k6" "$bin_dir/k6"
}

case $only in
  all) install_python_tools; install_node_tools; install_gitleaks; install_trivy ;;
  gitleaks) install_gitleaks ;;
  trivy) install_trivy ;;
  image) install_image_tools ;;
  iac) install_iac_tools ;;
  cluster) install_cluster_tools ;;
  k6) install_k6 ;;
  *) echo "usage: $0 [all|gitleaks|trivy|image|iac|cluster|k6]" >&2; exit 2 ;;
esac

if [[ -n ${GITHUB_PATH:-} ]]; then
  echo "$bin_dir" >>"$GITHUB_PATH"
fi
log "done. Add to PATH if needed: export PATH=\"$bin_dir:\$PATH\""
