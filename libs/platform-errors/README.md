# platform-errors

One error taxonomy for every service, and a framework-free model of
RFC 9457 problem details (`application/problem+json`). The Spring MVC
adapter that renders `Problem` arrives with the first service.

- `ErrorCategory`: validation (422), unauthenticated (401), forbidden (403),
  not found (404), conflict (409), rate limited (429), unavailable (503),
  internal (500). The category decides status and retryability.
- `ErrorCode`: `namespace.name` in kebab case, e.g. `billing.card-declined`.
  Codes are part of the public API: never change a published code's meaning.
- `ErrorCatalog`: the codes a module emits; duplicates fail at start-up.
  `PlatformErrors.catalog` holds the shared ones.
- `PlatformException` and `ValidationException`: expected failures whose
  `detail` is safe to show.
- `ProblemMapper`: turns any `Throwable` into a `Problem`. Unexpected
  exceptions and `INTERNAL` codes become `platform.internal` with a generic
  detail, `UNAVAILABLE` gets a generic detail, and extensions only accept
  JSON primitives, lists and maps, so internal messages
  never reach clients.

```kotlin
object BillingErrors {
    val CARD_DECLINED = ErrorCode("billing", "card-declined", ErrorCategory.CONFLICT)
    val catalog = ErrorCatalog(listOf(CARD_DECLINED))
}

val mapper = ProblemMapper(URI("https://example.org/problems/"))
val problem = mapper.toProblem(PlatformException(BillingErrors.CARD_DECLINED, "The card was declined"))
// problem.status == 409, problem.code == "billing.card-declined"
```

Rules: no framework, no product concept, line coverage at least 90%.
