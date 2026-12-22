# Learning note: Phase 1, Platform skeleton

Blocks 1 to 3 have their own notes ([1](phase-1-block-1.md),
[2](phase-1-block-2.md), [3](phase-1-block-3.md)). This one covers block 4 and
closes the phase.

## What was built

- Six shared libraries: errors for the web, security, persistence with row-level
  security, idempotency, outbox and messaging.
- The `reference` service: an item goes from the API through the outbox,
  Debezium and Kafka to a read model, as one trace.
- Canary releases judged by Prometheus, and image digests that the pipeline
  writes to Git.
- A web app with login, two languages and spans that join the services' traces.
- `task service:new`, which copies the reference service under a new name.
- An end-to-end run on k3d in CI, and every night API fuzzing and a security scan.

## Concepts

- **Transactional outbox**: the event is a row in the same transaction as the
  data. Inserting and deleting it at once keeps the table empty; Debezium reads
  the write-ahead log, not the table.
- **Replication slot**: PostgreSQL's bookmark for a reader. What the reader has
  not confirmed stays on disk, which saves events and can also fill the disk.
- **Inbox**: Kafka delivers at least once, so the consumer remembers event ids.
- **Row-level security**: the database itself hides other tenants' rows, even
  from a query that forgot the condition.
- **Trace context**: a `traceparent` travels in the HTTP header, in an outbox
  column and in a Kafka header. That is all it takes to join three transports.
- **Canary analysis**: the new version must prove itself on real requests; the
  release continues, waits or goes back without a person.
- **PKCE and tokens in memory**: a page cannot keep a secret, so login proves
  that the same page asked, and the token disappears with the page.

## What went wrong, and the lessons

- Events written before Debezium connected would have been lost, then, with the
  slot created first, would have blocked the stream: a slot decodes each change
  with the catalog of that moment, and the publication did not exist yet.
  Only a run against real PostgreSQL and Debezium showed it.
- The collector refused a setting its new version had switched off. Rendering
  manifests does not find that; starting them does.
- API fuzzing kept finding faults that example-based tests had missed:
  `{"name": false}` became an item called "false", and a control character at
  the start of a name was removed instead of refused. The last one needed about
  17,000 requests, so a single green run is not proof.
- The generated service failed the gate because its longer name moved a line
  break. "No manual edits" is only true once a pipeline has tried it.

## Try it locally

```bash
task cluster:up
task stack:profile -- min
task stack:up -- otel-collector   # observability; the canary analysis needs it
task stack:up -- reference
task stack:up -- web
kubectl --context k3d-vivara -n vivara-keycloak get secret keycloak-demo \
  -o jsonpath='{.data.password}' | base64 -d
```

Open <https://app.vivara.localhost>, sign in as `demo` with that password and
register an item. In <https://grafana.vivara.localhost>, Explore, Tempo, search
for the service `web`. Then run `tests/e2e/canary.sh reference` and watch a good
release pass and a broken one go back; `task stack:up -- reference` puts the
version from Git back afterwards.

`task service:new -- food-catalog` creates a service. To remove it before a
commit (this also drops other edits to `pom.xml` and the profiles):

```bash
git clean -fdx services/food-catalog contracts/openapi/food-catalog \
  contracts/events/food-catalog deploy/components/food-catalog
git checkout -- pom.xml deploy/profiles
```
