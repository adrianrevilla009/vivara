#!/usr/bin/env bash
# A replica set, also with one member, is what gives transactions and a log that can be followed.
set -euo pipefail
"$(cd "$(dirname "${BASH_SOURCE[0]}")/../../../tools/scripts" && pwd)/document-data.sh" replica-set
