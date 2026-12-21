# platform-kernel

Framework-free building blocks shared by every Vivara module. It depends on
the Kotlin standard library only, and every other `platform-*` library may
depend on it.

| Package | Contents |
| --- | --- |
| `kernel` | `Outcome<E, A>`: expected failures as values (`map`, `flatMap`, `fold`) |
| `kernel.time` | `TimeSource`: inject it instead of calling `Instant.now()` |
| `kernel.id` | `UuidV7` generator, `TenantId`, `ActorId` |
| `kernel.money` | `Money` in minor units, `Quantity` with a `MeasurementUnit` |
| `kernel.paging` | `Cursor`, `PageSize`, `PageRequest`, `Page` for cursor pagination |
| `kernel.context` | `Actor` (user, service, system) and `RequestContext` |

```kotlin
val time = TimeSource.fixed(Instant.parse("2026-12-21T10:00:00Z"))
val id = UuidV7(time).next()            // sorts by creation time
val price = Money.of(BigDecimal("19.99"), "EUR")
val total = price * 3                   // 59.97 EUR, no floating point

fun reserve(ctx: RequestContext): Outcome<String, Money> =
    if (total.isNegative()) Outcome.failure("negative total") else Outcome.success(total)
```

Rules: no framework, no product concept, line coverage at least 90%.
Arithmetic across currencies or units throws `IllegalArgumentException`,
because it is a programming error, not a business outcome.
