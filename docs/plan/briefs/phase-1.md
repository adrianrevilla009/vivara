# Phase 1 step briefs

## Step 1.1: Maven build, parent POM and BOM

Goal: one Maven reactor builds every Kotlin module with the same compiler
settings, quality plugins and pinned versions, and `task gate` runs it.

In scope: Maven Wrapper, root aggregator POM, `parent/platform-bom`,
`parent/platform-parent`, ktlint, detekt, JaCoCo coverage check, Maven
Enforcer, `task build` inside `task gate`, Maven cache in CI, ADR 0004.
Out of scope: PIT in CI (nightly pipeline, block 3), SonarQube Cloud
(block 3), Spring Boot starters (added with the first library that needs one).

Acceptance criteria:
1. `./mvnw verify` builds the reactor with JDK 21 and Maven from the wrapper.
2. Kotlin compiles with `jvmTarget` 21, strict JSR-305 and warnings as errors.
3. ktlint and detekt run in `verify` and fail the build on a violation.
4. JaCoCo fails `verify` below the module's line-coverage minimum
   (`coverage.line.minimum`, 0.90 for libraries).
5. Enforcer fails on a JDK or Maven older than the pins.
6. `task gate` runs the Maven build, so CI and the pre-push hook run it too.

Contracts touched: none.
Tests: the first library module (step 1.2) proves criteria 1 to 4 in CI; a
bats test checks that `task gate` includes the build.
Operational: none.
Risks and ADRs: ADR 0004 (build and code-quality tooling). detekt 1.x embeds
an older Kotlin compiler; if it rejects new syntax, the ADR records the
fallback.
Kotlin concepts: none yet (build only).

## Step 1.2: `platform-kernel` v0

Goal: the building blocks every service shares, with no framework.

Acceptance criteria:
1. `Result<E, A>`-style sealed outcome with `map`, `flatMap`, `fold`.
2. A clock abstraction (`java.time.Clock` based) and a fixed clock for tests.
3. UUIDv7 ids: time-ordered, version 7, variant bits correct, unique.
4. `Money` (amount and ISO 4217 currency, no floating point, no mixing of
   currencies) and `Quantity` with units.
5. Cursor pagination types (opaque cursor, page size limits).
6. `TenantId`, `ActorId` and an actor/tenant context value type.
7. Line coverage at least 90%.

Tests: unit tests per criterion. Kotlin concepts: value classes, sealed
interfaces, exhaustive `when`, `require`.

## Step 1.3: `platform-errors` v0

Goal: one error taxonomy and a framework-free `problem+json` model.

Acceptance criteria:
1. Error categories (validation, not found, conflict, forbidden,
   unauthenticated, rate limited, unavailable, internal) map to HTTP status.
2. Error codes are typed, namespaced and listed in a catalog; duplicates fail.
3. A `Problem` model follows RFC 9457 (type, title, status, detail, instance,
   extensions) and never exposes internal exception messages for internal
   errors.
4. Line coverage at least 90%.

## Step 1.4: `platform-testing` v0 with architecture rules

Goal: services get the hexagonal and shared-library rules as reusable tests.

Acceptance criteria:
1. Rules: `domain` depends on no other layer and no framework (Spring,
   Jakarta persistence, Jackson); `application` does not depend on adapters
   or bootstrap; adapters do not depend on each other's direction wrongly
   (`adapters-in` never on `adapters-out`); no package cycles.
2. Shared-library rule: `platform-*` code never depends on a service package.
3. Each rule passes on a well-formed fixture and fails on a broken fixture.
4. Test helpers: a frozen, steppable clock.
5. Line coverage at least 90%.

Risks and ADRs: ADR 0004 records ArchUnit instead of Konsist.
