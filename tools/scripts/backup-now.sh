#!/usr/bin/env bash
# Makes a whole copy of PostgreSQL and MongoDB now and waits for it. The log goes on by itself all the time.
set -euo pipefail
k() { kubectl --context k3d-vivara "$@"; }
name=now-$(date -u +%Y%m%d%H%M%S)
k -n vivara-backup create job "$name" --from=cronjob/mongodb-full
k -n vivara-postgres apply -f - <<YAML
apiVersion: postgresql.cnpg.io/v1
kind: Backup
metadata: {name: $name}
spec:
  method: barmanObjectStore
  cluster: {name: vivara}
YAML
k -n vivara-postgres wait "backup.postgresql.cnpg.io/$name" --for=jsonpath='{.status.phase}'=completed --timeout 600s
k -n vivara-backup wait "job/$name" --for=condition=Complete --timeout 600s
