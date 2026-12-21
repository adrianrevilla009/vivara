package io.github.adrianrevilla009.vivara.platform.testing.architecture

import com.tngtech.archunit.base.DescribedPredicate
import com.tngtech.archunit.core.domain.JavaClass
import com.tngtech.archunit.core.domain.JavaClasses
import com.tngtech.archunit.lang.ArchRule
import com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses

/** Shared libraries never depend on product code (plan: rules for shared code). */
object SharedLibraryRules {
    const val ROOT = "io.github.adrianrevilla009.vivara"
    const val PLATFORM = "$ROOT.platform"

    /** No `platform` class may depend on a class elsewhere under [root]. */
    fun rules(
        root: String = ROOT,
        platform: String = PLATFORM,
    ): List<ArchRule> {
        require(platform.startsWith("$root.")) { "$platform is not under $root" }
        return listOf(
            noClasses()
                .that()
                .resideInAPackage("$platform..")
                .should()
                .dependOnClassesThat(ProductCode(root, platform))
                .because("shared libraries never mention a product concept"),
        )
    }

    fun check(classes: JavaClasses) = rules().forEach { it.check(classes) }

    private class ProductCode(
        private val root: String,
        private val platform: String,
    ) : DescribedPredicate<JavaClass>(
            "reside under $root but outside $platform",
        ) {
        override fun test(input: JavaClass): Boolean {
            val pkg = input.packageName
            val underRoot = pkg == root || pkg.startsWith("$root.")
            val underPlatform = pkg == platform || pkg.startsWith("$platform.")
            return underRoot && !underPlatform
        }
    }
}
