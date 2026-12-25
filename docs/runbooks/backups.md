# Runbook: backups and restore

Switch them on with `task stack:up -- backup` ([design](../adr/0020-backups-and-restore.md)). The store is `seaweedfs`, bucket `backups`.

| | PostgreSQL | MongoDB |
| --- | --- | --- |
| Whole copy | every night, 02:30 UTC | every night, 02:15 UTC |
| Changes | all the time, at the latest every 5 minutes | every 5 minutes |
| Kept | 14 days | 14 days |
| Look | `kubectl -n vivara-postgres get backups` | `kubectl -n vivara-backup get jobs` |

Measured by the [drill of 2026-12-25](https://github.com/adrianrevilla009/vivara/actions/runs/51717237616/job/159875125466) with little data: the last change was stored after 216 seconds, and the
restore of both databases took 235 seconds.

`task backup:now` makes a whole copy of both, for example before a risky migration.

## Bring the databases back

1. Decide on the moment. After a disaster: none, which means the end of the log; if PostgreSQL does not
   run any more, say when it was lost: `LOST=2026-12-24T10:30:00Z task restore`. A time that is too early does no harm. After a wrong command: the last second before it, in UTC. While the log of MongoDB does not reach that time yet, the script says so and changes nothing.
2. `task restore -- 2026-12-24T10:30:00Z` (or `task restore`). It asks, because **what is in the databases now is lost**. All services
   stop until it is done.
3. If even the object `cluster/vivara` is gone, the script cannot know which archive to read. The names are the folders in
   `backups/postgres`. The right one is the newest with a finished copy under `base/`; the first of all is called `vivara`. For example:
   `ARCHIVE=vivara-20261224103000 task restore`. A moment before an earlier restore is only in the archive from before it.
4. Sign in, look at the timetable, the diary and a chat. Look at the alerts for a quarter of an hour.
5. Make sure that the erasures end: the runbook of [`identity`](../../services/identity/docs/runbook.md) says how.

The script can be started again when a step fails. It remembers how many pods each service had in the annotation
`vivara.io/replicas`, and which archive it reads in `vivara.io/restored-from` of the cluster, until the new archive has a whole copy.
If it failed after the old cluster was deleted and before the new one was there, give it the archive that it named: `ARCHIVE=…`.
MongoDB gets no copies until its restore succeeded, so do not leave it half way.

Every restore begins a new archive, and only the current one forgets by itself after 14 days. People who were erased are still in the
old one, so **delete it 14 days later** (also all of them, 14 days after the component was switched off):

```bash
kubectl --context k3d-vivara -n vivara-seaweedfs exec -i seaweedfs-0 -- weed shell <<<'fs.rm -r /buckets/backups/postgres/<old archive>'
```

## When an alert calls

| Alert | Look at | Do |
| --- | --- | --- |
| BackupTooOld, PostgreSQL | `kubectl -n vivara-postgres describe backups`, the log of `vivara-1` | Repair the store, then `task backup:now` |
| BackupTooOld, MongoDB | The log of the last job of `mongodb-full` in `vivara-backup` | The same |
| BackupLogStopped, PostgreSQL | The log of `vivara-1`, lines with `wal-archive` | Soon: PostgreSQL keeps the log until it is stored, and its disk fills up |
| BackupLogStopped, MongoDB | The log of the last job of `mongodb-log` | If it stopped for more than 15 minutes there is a gap: `task backup:now` begins anew |

## Measured

The suite `recovery` of the `e2e` workflow writes the numbers into its log: how long the last change waited until it was stored, and
how long the restore took. The numbers of the exit gate are in [phase 9](../plan/phase-9.md).
