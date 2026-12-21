# ADR 0004: Maven build and code-quality tooling

- Status: accepted
- Date: 2026-12-21
- Deciders: Claude Code (approval delegated by the owner)

## Context

The plan fixes Maven for the build and asks phase 0 or 1 to choose how
ktlint, detekt, PIT and the architecture tests run under Maven, since their
Maven integrations vary in maturity. Gates must be identical on the laptop
and in CI and must run on free GitHub runners.

## Decision

- **Maven Wrapper** (`only-script`, Maven 3.9.11 from `tools/versions.env`,
  distribution checked by SHA-256). The JDK is the only local prerequisite.
- **Layout:** a root aggregator `pom.xml`; `parent/platform-bom` pins library
  versions (Kotlin, Spring Boot, Testcontainers and test libraries imported as
  BOMs); `parent/platform-parent` inherits the BOM and pins plugin versions
  and build conventions. Every Kotlin module inherits `platform-parent`.
  Inheritance replaces importing the BOM because Maven 3 cannot import a BOM
  built in the same reactor.
- **Kotlin compiler:** `jvmTarget` 21, `-Xjsr305=strict`, `-Werror`.
- **ktlint** through `com.github.gantsign.maven:ktlint-maven-plugin`
  (bundles ktlint 1.8), goal `check` in `verify`.
- **detekt** through `com.github.ozsie:detekt-maven-plugin` 1.23.8, goal
  `check-with-type-resolution` in `verify`, so type-aware rules such as
  `UnsafeCallOnNullableType` (the `!!` ban) work. Config in
  `config/detekt/detekt.yml`, built on the defaults, zero issues allowed.
- **JaCoCo** `check` in `verify` on line coverage, with the minimum set per
  module by `coverage.line.minimum` (0.90 libraries, 0.85 services).
  JaCoCo cannot see the bodies of `inline` functions, so shared code avoids
  `inline` unless it needs reified types or non-local returns.
- **Maven Enforcer:** minimum JDK and Maven, explicit plugin versions, no
  duplicate dependency declarations. Module cycles are already rejected by
  the Maven reactor.
- **Architecture tests with ArchUnit** (`archunit-junit5`) instead of Konsist.
  ArchUnit reads bytecode, so it does not depend on the Kotlin compiler
  version; Konsist parses sources with an embedded compiler and its 1.0 line
  is still in beta. The rules ship in `platform-testing` (step 1.4).
- **PIT** (`pitest-maven` with `pitest-junit5-plugin`) runs in the nightly
  pipeline (block 3), not in the pull-request gate. The Kotlin mutation
  filter from Arcmutate needs a licence, so it is not used; PIT runs on
  bytecode and its score is read with that noise in mind.
- **`task build`** runs `./mvnw -B -ntp verify` and is part of `task gate`.
  CI caches `~/.m2` through `actions/setup-java`.

## Alternatives considered

- Gradle: faster incremental builds, but the plan chose Maven because the
  owner knows it.
- Spring Boot starter parent as the parent POM: it would hide plugin
  versions and couple framework-free libraries to Spring Boot.
- detekt 2.0: still alpha. ktlint and detekt from their CLIs: extra
  downloads and scripts that the Maven plugins already handle.
- Konsist: see above; may be revisited when 1.0 is stable.

## Consequences

One `./mvnw verify` runs every Java-side check, and the gate gets slower as
modules grow; CI will build only affected modules when that matters (block 3).
detekt 1.23 embeds an older Kotlin compiler than ours; if it fails on new
syntax, detekt 2.0 or the CLI replaces the plugin in a new ADR.
Shared libraries inherit Spring Boot's dependency management through the BOM
(management only, no dependency), so a Boot upgrade can move the versions of
their test libraries; if that bites, a framework-free BOM splits from a
service BOM that imports Boot.
