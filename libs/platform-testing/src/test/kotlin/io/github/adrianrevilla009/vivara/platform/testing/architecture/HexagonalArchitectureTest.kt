package io.github.adrianrevilla009.vivara.platform.testing.architecture

import com.tngtech.archunit.core.importer.ClassFileImporter
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import org.junit.jupiter.api.Test

class HexagonalArchitectureTest {
    private val ruleNames =
        listOf(
            "domain-allow-list",
            "application-to-adapters",
            "inbound-to-outbound",
            "outbound-to-inbound",
            "layers-only",
            "cycles",
        )

    /** Names of the rules that the fixture service at [servicePackage] breaks. */
    private fun broken(servicePackage: String): List<String> {
        val classes = ClassFileImporter().importPackages(servicePackage)
        return HexagonalArchitecture
            .rules(servicePackage)
            .mapIndexedNotNull { i, rule -> ruleNames[i].takeIf { rule.evaluate(classes).hasViolation() } }
    }

    @Test
    fun `a well-formed service passes every rule`() {
        broken("fixtures.good.shop").shouldBeEmpty()
    }

    @Test
    fun `each broken fixture fails exactly its rule`() {
        broken("fixtures.domainleak.shop") shouldBe listOf("domain-allow-list")
        broken("fixtures.framework.shop") shouldBe listOf("domain-allow-list")
        broken("fixtures.vendor.shop") shouldBe listOf("domain-allow-list")
        broken("fixtures.appleak.shop") shouldBe listOf("application-to-adapters")
        broken("fixtures.inleak.shop") shouldBe listOf("inbound-to-outbound")
        broken("fixtures.outleak.shop") shouldBe listOf("outbound-to-inbound")
        broken("fixtures.cycle.shop") shouldBe listOf("cycles")
        broken("fixtures.stray.shop") shouldBe listOf("layers-only")
    }

    @Test
    fun `check fails with a readable message on a violation and passes on a good service`() {
        val good = ClassFileImporter().importPackages("fixtures.good.shop")
        HexagonalArchitecture.check("fixtures.good.shop", good)
        val bad = ClassFileImporter().importPackages("fixtures.appleak.shop")
        shouldThrow<AssertionError> { HexagonalArchitecture.check("fixtures.appleak.shop", bad) }
            .message shouldContain "use cases reach the outside only through ports"
    }

    @Test
    fun `importService leaves out test classes, and an empty import fails the check`() {
        // Fixtures live in test sources, so a production-only import finds none of them.
        HexagonalArchitecture.importService("fixtures.good.shop").size shouldBe 0
        shouldThrow<IllegalArgumentException> { HexagonalArchitecture.check("fixtures.good.shop") }
    }

    @Test
    fun `rejects a blank service package`() {
        shouldThrow<IllegalArgumentException> { HexagonalArchitecture.rules(" ") }
    }
}
