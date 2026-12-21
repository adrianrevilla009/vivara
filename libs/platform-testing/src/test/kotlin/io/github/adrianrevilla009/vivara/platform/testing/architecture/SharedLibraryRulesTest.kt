package io.github.adrianrevilla009.vivara.platform.testing.architecture

import com.tngtech.archunit.core.importer.ClassFileImporter
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class SharedLibraryRulesTest {
    private val root = "fixtures.lib.root"
    private val kernel = "$root.platform.kernel"

    private fun hasViolation(library: String): Boolean {
        val classes = ClassFileImporter().importPackages(library)
        return SharedLibraryRules.rules(library, root, kernel).any { it.evaluate(classes).hasViolation() }
    }

    @Test
    fun `a library may use itself, the kernel and third-party code`() {
        hasViolation("$root.platform.clean") shouldBe false
    }

    @Test
    fun `a library must not use product code`() {
        hasViolation("$root.platform.leaky") shouldBe true
    }

    @Test
    fun `a library must not use another non-kernel library`() {
        hasViolation("$root.platform.coupled") shouldBe true
    }

    @Test
    fun `the real kernel and testing libraries follow the rule`() {
        SharedLibraryRules.check(SharedLibraryRules.KERNEL)
        SharedLibraryRules.check("${SharedLibraryRules.ROOT}.platform.testing")
    }

    @Test
    fun `refuses a library outside the root or with no classes`() {
        shouldThrow<IllegalArgumentException> { SharedLibraryRules.rules("c.platform.x") }
        shouldThrow<IllegalArgumentException> {
            SharedLibraryRules.check(
                "${SharedLibraryRules.ROOT}.platform.missing",
            )
        }
    }
}
