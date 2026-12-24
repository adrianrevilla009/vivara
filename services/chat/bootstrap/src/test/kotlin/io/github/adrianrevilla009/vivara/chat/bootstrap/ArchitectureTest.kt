package io.github.adrianrevilla009.vivara.chat.bootstrap

import com.mongodb.client.MongoClient
import com.mongodb.client.MongoCollection
import com.mongodb.client.MongoDatabase
import com.tngtech.archunit.core.importer.ClassFileImporter
import com.tngtech.archunit.core.importer.ImportOption
import com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses
import io.github.adrianrevilla009.vivara.platform.testing.architecture.HexagonalArchitecture
import org.junit.jupiter.api.Test

private const val CHAT = "io.github.adrianrevilla009.vivara.chat"

class ArchitectureTest {
    @Test
    fun `dependencies point inward`() {
        HexagonalArchitecture.check(CHAT)
    }

    /** MongoDB has no row-level security: whoever holds its collections can read every tenant. */
    @Test
    fun `only a few classes reach the database without a tenant`() {
        val classes = ClassFileImporter().withImportOption(ImportOption.DoNotIncludeTests()).importPackages(CHAT)
        noClasses()
            .that()
            .haveNameNotMatching(
                ".*\\.(TenantDocuments|TenantCollection|Storage|MongoRounds|MongoPlaces|ChangeFeed)([$].*)?",
            ).should()
            .dependOnClassesThat()
            .belongToAnyOf(MongoClient::class.java, MongoDatabase::class.java, MongoCollection::class.java)
            .check(classes)
    }
}
