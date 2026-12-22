# platform-outbox

- `Outbox.append(event)` publishes an event if, and only if, the surrounding
  transaction commits. Debezium reads the insert from the write-ahead log; the
  row is deleted at once, so the table stays empty (ADR 0007). The event carries
  the current `traceparent`.
- `Inbox.firstTime(consumer, tenant, eventId)` is false for an event this
  consumer already handled. Call it in the transaction that handles the event.

Both need a tenant transaction and `classpath:db/platform` in
`spring.flyway.locations`. The stream `billing.invoice.v1` becomes the topic
`vivara.billing.invoice.v1`.
