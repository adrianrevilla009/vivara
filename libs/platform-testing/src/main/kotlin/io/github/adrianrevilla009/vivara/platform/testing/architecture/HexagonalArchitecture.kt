package io.github.adrianrevilla009.vivara.platform.testing.architecture

import com.tngtech.archunit.core.domain.JavaClasses
import com.tngtech.archunit.core.importer.ClassFileImporter
import com.tngtech.archunit.core.importer.ImportOption
import com.tngtech.archunit.lang.ArchRule
import com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes
import com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses
import com.tngtech.archunit.library.dependencies.SlicesRuleDefinition.slices

/**
 * The hexagonal dependency rule for one service, as ArchUnit rules.
 *
 * Package layout under the service package, e.g. `...vivara.booking`, one
 * package per Maven module: `domain`, `application`, `adapters.inbound`
 * (module `adapters-in`; `in` is a Kotlin keyword), `adapters.outbound`
 * (module `adapters-out`) and `bootstrap`. Dependencies point inward only.
 */
object HexagonalArchitecture {
    /** All the domain may use besides itself: the JDK, Kotlin and the platform kernel. */
    val DOMAIN_ALLOWED_PACKAGES =
        listOf("java..", "kotlin..", "org.jetbrains.annotations..", "${SharedLibraryRules.KERNEL}..")

    @Suppress("SpreadOperator") // runs once per test class; the copy is irrelevant
    fun rules(servicePackage: String): List<ArchRule> {
        require(servicePackage.isNotBlank()) { "servicePackage must not be blank" }
        val domain = "$servicePackage.domain.."
        val application = "$servicePackage.application.."
        val inbound = "$servicePackage.adapters.inbound.."
        val outbound = "$servicePackage.adapters.outbound.."
        val bootstrap = "$servicePackage.bootstrap.."
        return listOf(
            classes()
                .that()
                .resideInAPackage(domain)
                .should()
                .onlyDependOnClassesThat()
                .resideInAnyPackage(domain, *DOMAIN_ALLOWED_PACKAGES.toTypedArray())
                .because("the domain is pure Kotlin: no other layer, framework or vendor SDK"),
            noClasses()
                .that()
                .resideInAPackage(application)
                .should()
                .dependOnClassesThat()
                .resideInAnyPackage(inbound, outbound, bootstrap)
                .because("use cases reach the outside only through ports"),
            noClasses()
                .that()
                .resideInAPackage(inbound)
                .should()
                .dependOnClassesThat()
                .resideInAnyPackage(outbound, bootstrap)
                .because("inbound adapters call use cases, never outbound adapters"),
            noClasses()
                .that()
                .resideInAPackage(outbound)
                .should()
                .dependOnClassesThat()
                .resideInAnyPackage(inbound, bootstrap)
                .because("outbound adapters implement ports and know nothing of callers"),
            classes()
                .that()
                .resideInAPackage("$servicePackage..")
                .should()
                .resideInAnyPackage(domain, application, inbound, outbound, bootstrap)
                .because("code outside the five layers would escape every other rule"),
            slices()
                .matching("$servicePackage.(**)")
                .should()
                .beFreeOfCycles()
                .because("package cycles hide layering mistakes"),
        ).map { it.allowEmptyShould(true) } // a young service may not have every layer yet
    }

    /** Production classes (no tests) of [servicePackage] on the classpath. */
    fun importService(servicePackage: String): JavaClasses =
        ClassFileImporter()
            .withImportOption(ImportOption.DoNotIncludeTests())
            .importPackages(servicePackage)

    /**
     * Fails with every violation listed when the service breaks a rule. An
     * empty import fails too, because it means a wrong package name.
     */
    fun check(
        servicePackage: String,
        classes: JavaClasses = importService(servicePackage),
    ) {
        require(classes.isNotEmpty()) { "No classes found in $servicePackage" }
        rules(servicePackage).forEach { it.check(classes) }
    }
}
