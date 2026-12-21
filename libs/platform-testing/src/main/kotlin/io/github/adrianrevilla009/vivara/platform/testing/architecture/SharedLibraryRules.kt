package io.github.adrianrevilla009.vivara.platform.testing.architecture

import com.tngtech.archunit.base.DescribedPredicate
import com.tngtech.archunit.core.domain.JavaClass
import com.tngtech.archunit.core.domain.JavaClasses
import com.tngtech.archunit.core.importer.ClassFileImporter
import com.tngtech.archunit.core.importer.ImportOption
import com.tngtech.archunit.lang.ArchRule
import com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses

/**
 * Rules for shared code (plan, "Rules for shared code"): a library depends
 * only on itself, `platform-kernel` and third-party code, so it never knows
 * a product concept and libraries cannot form cycles.
 */
object SharedLibraryRules {
    const val ROOT = "io.github.adrianrevilla009.vivara"
    const val KERNEL = "$ROOT.platform.kernel"

    /**
     * Rules for the library whose code lives in [library], e.g.
     * `io.github.adrianrevilla009.vivara.platform.errors`.
     */
    fun rules(
        library: String,
        root: String = ROOT,
        kernel: String = KERNEL,
    ): List<ArchRule> {
        require(library.startsWith("$root.")) { "$library is not under $root" }
        return listOf(
            noClasses()
                .that()
                .resideInAPackage("$library..")
                .should()
                .dependOnClassesThat(OtherFirstPartyCode(root, listOf(library, kernel)))
                .because("a shared library uses only itself, platform-kernel and third-party code"),
        )
    }

    /** Checks the production classes of [library] on the classpath. */
    fun check(library: String) {
        val classes = ClassFileImporter().withImportOption(ImportOption.DoNotIncludeTests()).importPackages(library)
        require(classes.isNotEmpty()) { "No classes found in $library" }
        check(library, classes)
    }

    fun check(
        library: String,
        classes: JavaClasses,
    ) = rules(library).forEach { it.check(classes) }

    private class OtherFirstPartyCode(
        private val root: String,
        private val allowed: List<String>,
    ) : DescribedPredicate<JavaClass>("reside under $root but outside $allowed") {
        override fun test(input: JavaClass): Boolean {
            val pkg = input.packageName
            return pkg.isUnder(root) && allowed.none { pkg.isUnder(it) }
        }

        private fun String.isUnder(prefix: String) = this == prefix || startsWith("$prefix.")
    }
}
