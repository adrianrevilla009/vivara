# Learning note: Phase 1, block 1, build and libraries

## What was built

- A Maven reactor: wrapper, `platform-bom` for library versions,
  `platform-parent` for compiler settings and quality plugins. `task build`
  (`./mvnw verify`) is part of `task gate`.
- `platform-kernel`: `Outcome`, `TimeSource`, UUIDv7 ids, typed `TenantId`
  and `ActorId`, `Money`, `Quantity`, cursor pagination, `RequestContext`.
- `platform-errors`: error categories, namespaced codes, a catalog, and an
  RFC 9457 `Problem` model that never leaks internal messages.
- `platform-testing`: ArchUnit rules for the hexagonal layers and shared
  libraries, and a steppable test clock.

## Concepts introduced

- **Value classes.** `@JvmInline value class TenantId(val value: UUID)` is a
  distinct type at compile time and a bare UUID at run time.
- **Sealed hierarchies.** `Outcome` and `Actor` are sealed, so `when` over
  them must handle every case, and the compiler says when one is missing.
- **Variance.** `Outcome<out E, out A>` with `Nothing` lets
  `Outcome.Failure("x")` stand in for any `Outcome<String, A>`.
- **Invariants in `init`.** `require(...)` in a constructor means an invalid
  `Money` or `PageSize` cannot exist.
- **Testing the tests.** Each architecture rule has a fixture that must
  break it; a rule that cannot fail proves nothing.
- **Coverage caveat.** JaCoCo cannot see `inline` function bodies, so shared
  code avoids `inline` unless it needs reified types.

## Try it locally (WSL2)

```bash
./mvnw verify                      # builds and checks every module
./mvnw -pl libs/platform-kernel verify
./mvnw ktlint:format               # fixes formatting
open libs/platform-kernel/target/site/jacoco/index.html
```
