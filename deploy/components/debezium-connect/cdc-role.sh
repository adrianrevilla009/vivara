#!/usr/bin/env bash
# Creates the PostgreSQL role Debezium reads the write-ahead log with.
set -euo pipefail
"$(cd "$(dirname "${BASH_SOURCE[0]}")/../../../tools/scripts" && pwd)/service-data.sh" cdc-role
