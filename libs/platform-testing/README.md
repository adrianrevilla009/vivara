# platform-testing

Test helpers and architecture rules for every Vivara module. Add it with
`<scope>test</scope>`; it depends on `platform-kernel` and ArchUnit only.

## Hexagonal rules

Under a service package such as `io.github.adrianrevilla009.vivara.booking`,
code lives in `domain`, `application`, `adapters.inbound`,
`adapters.outbound` and `bootstrap`. `HexagonalArchitecture.rules` enforces:

1. `domain` uses no other layer and no framework (Spring, Jakarta, Jackson,
   jOOQ, Kafka).
2. `application` never uses adapters or bootstrap; it reaches out through ports.
3. `adapters.inbound` never uses `adapters.outbound`, and the reverse.
4. No package cycles inside the service.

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

`SharedLibraryRules` fails when code under `...vivara.platform` depends on
anything else under `...vivara`, i.e. product code.

## Time

`SteppableTimeSource` is a frozen `TimeSource` that tests move forward with
`advance(Duration)` or `set(Instant)`, never backwards.

Rules for this library: no product concept, line coverage at least 90%.
Every rule is proved by a well-formed fixture that passes and a broken
fixture per rule that fails (`src/test/kotlin/fixtures`).
