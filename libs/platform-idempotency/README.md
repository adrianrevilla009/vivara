# platform-idempotency

`IdempotencyStore.once(tenant, key, fingerprint) { ... }` runs a command once
per tenant and `Idempotency-Key` and returns its first result on a retry. The
same key from another user or for another request is `KeyReused`. Call it inside the command's
tenant transaction: key and change commit together, and a concurrent retry
waits. Keys are kept for seven days.

Add `classpath:db/platform` to `spring.flyway.locations` for the table.
