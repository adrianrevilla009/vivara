# platform-testing

Test helpers and architecture rules for every Vivara module. Add it with
`<scope>test</scope>`; it depends on `platform-kernel` and ArchUnit only.

## Hexagonal rules

Under a service package such as `io.github.adrianrevilla009.vivara.booking`,
code lives in `domain`, `application`, `adapters.inbound` (module
`adapters-in`, since `in` is a Kotlin keyword), `adapters.outbound` (module
`adapters-out`) and `bootstrap`. `HexagonalArchitecture.rules` enforces:

1. `domain` depends only on itself, the JDK, Kotlin and `platform-kernel`
   (an allow-list, so no framework or vendor SDK gets in).
2. `application` never uses adapters or bootstrap; it reaches out through ports.
3. `adapters.inbound` never uses `adapters.outbound`, and the reverse.
4. Every class sits in one of the five layer packages.
5. No package cycles inside the service.

```kotlin
class ArchitectureTest {
    @Test
    fun `booking follows the hexagonal rules`() =
        HexagonalArchitecture.check("io.github.adrianrevilla009.vivara.booking")
}
```

`check` imports production classes only and fails if it finds none, so a
misspelt package cannot pass silently. Missing layers are allowed while a
service grows.

## Shared-library rule

`SharedLibraryRules.check("io.github.adrianrevilla009.vivara.platform.errors")`
fails when the library depends on any first-party code other than itself and
`platform-kernel`: no product code and no other library. Every library except
the kernel runs it in its own tests; the kernel is checked from here.

## Time

`SteppableTimeSource` is a frozen `TimeSource` that tests move forward with
`advance(Duration)` or `set(Instant)`, never backwards.

Rules for this library: no product concept, line coverage at least 90%.
Every rule is proved by a well-formed fixture that passes and a broken
fixture per rule that fails (`src/test/kotlin/fixtures`).

`TestPostgres` and `TestKafka` start one container per module at the versions
the cluster runs. PostgreSQL tests connect as a role that is no superuser, so
row-level security is really enforced. `TestTokenIssuer` signs tokens and serves
its key:

```kotlin
@JvmStatic
@DynamicPropertySource
fun properties(registry: DynamicPropertyRegistry) =
    TestPostgres.register { name, value -> registry.add(name, value) }
```
