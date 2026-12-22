# platform-messaging

- `ConsumerRecord.toEnvelope()` reads the event id, tenant and type from the
  headers.
- `AvroEventCodec.load("events/item-registered/v1")` reads every schema
  revision (`1.avsc`, `2.avsc`, ...) and refuses one that cannot read its
  predecessor. It writes the newest and reads all.
- A failing listener is retried with exponential backoff
  (`vivara.messaging.max-retries`, `first-retry-after`), then the message goes to
  `<topic>-dlt` and the partition continues. While the database is down it keeps
  retrying, at most a minute apart. `MalformedEventException` skips the
  retries.
