#!/usr/bin/env bash
# Scans the dependencies declared under a directory with Trivy and fails on
# fixable high or critical vulnerabilities (ADR 0006).
# Usage: scan-dependencies.sh [directory]   (default: the repository)
set -euo pipefail

repo_root=$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)
exec trivy fs --quiet --scanners vuln --severity HIGH,CRITICAL --ignore-unfixed \
  --skip-dirs '**/target' --skip-dirs '**/node_modules' --skip-dirs .cache \
  --skip-version-check --exit-code 1 "${1:-$repo_root}"
