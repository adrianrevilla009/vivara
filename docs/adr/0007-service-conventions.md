# ADR 0007: Conventions of a Vivara service

- Status: accepted
- Date: 2026-12-22
- Deciders: Claude Code (approval delegated by the owner)

## Context

The first service is copied by every later one, so its choices repeat. The
plan fixes the patterns (hexagonal, outbox, inbox, RLS, Avro, OpenAPI-first)
and leaves the mechanics open.

## Decision

- **Spring in shared libraries**: a library with a framework-free core
  (`platform-errors`, `platform-idempotency`) marks its Spring dependencies
  `optional`, so domain and application code can use the core without them. The
  other libraries are adapters by nature and depend on Spring plainly. No
  separate starter modules, so their number stays small. Auto-configuration switches it on.
- **Tenant isolation**: one database and one role per service. Every tenant
  table has `FORCE ROW LEVEL SECURITY` with a policy on `app.tenant_id`, which
  `TenantTransaction` sets for the transaction only. Without it no row is
  visible, so forgetting the tenant fails closed.
- **Outbox rows are inserted and deleted in the same transaction.** Debezium
  reads the insert from the write-ahead log, the table stays empty and no
  purge job is needed. The event is as durable as the log: the replication
  slot keeps it until Debezium confirms it. Publication and slot are created with the
  database, before the service takes a request, and removed only after the
  service has stopped and Debezium has caught up.
- **CDC role**: Debezium connects as `vivara_cdc`, which may select from outbox
  tables only. Its replication right still lets it decode every change of a
  database, past grants and row-level security, so its password is treated as
  access to all tenants and lives only in the Connect namespace.
- **Events** are Avro in single-object encoding, so each message carries the
  fingerprint of its schema. Services bundle every revision of a schema from
  `contracts/events/`, so neither producer nor consumer needs the registry at
  run time. A new revision must be backward compatible (tested); a breaking
  change is a new version directory and topic.
- **Event metadata** (id, tenant, type, `traceparent`) travels in Kafka headers.
- **Tracing** uses the OpenTelemetry Java agent, added to the image at build
  time so it is scanned and signed. The outbox stores the `traceparent`, which
  continues the trace in the consumer.
- **Idempotency keys** are stored in PostgreSQL in the command's transaction,
  so the key and the change commit or roll back together.
- **HTTP contracts**: controllers are written by hand and checked against the
  OpenAPI document (operations in the build, responses by Schemathesis on the
  running service). The web client is generated from the same document.
- **One origin for the browser**: `app.vivara.localhost` serves the web app and
  `/api/<service>/`, so there is no CORS and no cross-site token.

## Alternatives considered

- A starter module per library: twice the modules for the same isolation.
- Registry-aware Avro serializers: every write would depend on the registry.
- Generated Spring interfaces from OpenAPI: generated Kotlin does not pass our
  linters and ties us to the generator's Spring support.
- Valkey for idempotency keys: cannot commit together with the change.

## Consequences

A lost replication slot loses unread events, so slot health becomes an alert
when alerts arrive. Read models are eventually consistent: a list may miss an
item for a moment after it was created.
