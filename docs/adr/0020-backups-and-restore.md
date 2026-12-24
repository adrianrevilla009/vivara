# ADR 0020: Backups and restore

- Status: accepted
- Date: 2026-12-24
- Deciders: Claude Code (approval delegated by the owner)

## Context

Everything that matters is in PostgreSQL (one instance, a database per service and one for Keycloak) and in MongoDB (chat). Services
tell each other through Kafka, and Debezium reads the logs of both databases to do so. A database that comes back older than
the rest of the system must not break this, and must not bring back people who asked to be forgotten.

## Decision

- **An object store that speaks S3** holds the copies: SeaweedFS, in the plan's stack, as one process.
- **PostgreSQL: the operator's own support for Barman.** A whole copy every night, and the write-ahead log all the time, at the latest
  every five minutes. Together they lead to any second of the last 14 days.
- **MongoDB: two jobs of our own.** `mongodump` every night, and every five minutes the last quarter of an hour of the oplog. The parts overlap,
  because an entry can be replayed twice and a missing one cannot be found again.
- **All databases come back together, to the same moment.** One instance has one log, and a booking without its invoice helps nobody.
- **Services stop during a restore.** Afterwards their consumer groups go back to five minutes before that moment. They remember
  the ids of what they had, so hearing it again changes nothing.
- **Debezium starts anew.** The replication slots are made again and the old places in the logs are thrown away.
- **People who were erased since are erased again.** The wishes are in a topic of Kafka that keeps them for 21 days, longer than any copy
  lives. The restore reads them and `identity` begins both rounds again.
- **The drill runs in CI** (suite `recovery` of the `e2e` workflow): it deletes both databases with their volumes, restores them, and
  compares every table with what it held.

## Alternatives considered

- The Barman plugin of CloudNativePG: the way of the future, but it needs cert-manager, which is not in the plan's stack.
- Snapshots of volumes: k3d has none, and without a log they lose up to a day.
- `pg_dump` for each service: simple, but loses a day, and every database is of another moment.
- Percona Backup for MongoDB: does the same as the two jobs with an agent beside every member. Worth it with more than one member.
- MinIO: its community edition is no longer maintained.

## Consequences

- A disaster costs at most about five minutes of changes, and the time of a restore. The runbook has the measured numbers.
- The operator removes its own support for Barman in version 1.32. Before that update: cert-manager and the plugin, which reads the same archive.
- The store runs in the cluster that it protects. It helps against a broken database and a wrong command, not against a lost
  computer. In the cloud the copies belong into Blob Storage in another region, with a lock against deletion.
- After going back to an earlier moment, Kafka still tells of things that happened after it. A list may then show a class or a message
  that its owner does not know any more. After a disaster, when one goes to the end of the log, there is next to nothing of this.
- Kafka is not in the backup. If it is lost too, events of the last moments are lost, and so are the wishes to be forgotten since the copy: ask Keycloak's
  deleted accounts, or whoever keeps the mails.
- An erased person stays in the copies for up to 14 days. The privacy policy has to say so. After a restore the old archive is deleted by hand
  ([runbook](../runbooks/backups.md)).
