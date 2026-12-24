# backup

Copies PostgreSQL and MongoDB into the object store [`seaweedfs`](../seaweedfs/README.md): a whole copy every night, and the changes at the
latest every five minutes. Design: [ADR 0020](../../../docs/adr/0020-backups-and-restore.md). How to use it and how to
bring the databases back: [runbook](../../../docs/runbooks/backups.md).

- `postgres.yaml` and `schedule.yaml` tell the operator of PostgreSQL what to do; it makes the copies itself.
- `manifests/cronjobs.yaml` runs `mongodb.sh` in the image of MongoDB and then `store.sh` in the image of curl.
- `cleanup.sh` takes the archive away from PostgreSQL. The copies stay in the store.
