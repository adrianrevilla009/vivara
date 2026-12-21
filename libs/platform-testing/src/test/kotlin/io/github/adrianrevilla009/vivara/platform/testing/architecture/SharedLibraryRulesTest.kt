package io.github.adrianrevilla009.vivara.platform.testing.architecture

import com.tngtech.archunit.core.importer.ClassFileImporter
import com.tngtech.archunit.core.importer.ImportOption
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class SharedLibraryRulesTest {
    private val root = "fixtures.lib.root"
    private val platform = "fixtures.lib.root.platform"

    private fun hasViolation(vararg packages: String): Boolean {
        val classes = ClassFileImporter().importPackages(*packages)
        return SharedLibraryRules.rules(root, platform).any { it.evaluate(classes).hasViolation() }
    }

    @Test
    fun `platform code may use other platform code`() {
        hasViolation("$platform.clean", "$platform.other") shouldBe false
    }

    @Test
    fun `platform code must not use product code`() {
        hasViolation("$platform.leaky", "$root.booking") shouldBe true
    }

    @Test
    fun `the real shared libraries on this classpath follow the rule`() {
        val classes =
            ClassFileImporter()
                .withImportOption(ImportOption.DoNotIncludeTests())
                .importPackages(SharedLibraryRules.PLATFORM)
        SharedLibraryRules.check(classes)
    }

    @Test
    fun `the platform package must sit under the root`() {
        shouldThrow<IllegalArgumentException> { SharedLibraryRules.rules("a.b", "c.platform") }
    }
}
