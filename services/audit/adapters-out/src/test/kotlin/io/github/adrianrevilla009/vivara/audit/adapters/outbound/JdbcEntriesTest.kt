package io.github.adrianrevilla009.vivara.audit.adapters.outbound

import io.github.adrianrevilla009.vivara.audit.application.Entries
import io.github.adrianrevilla009.vivara.audit.application.TenantWork
import io.github.adrianrevilla009.vivara.audit.domain.ActorType
import io.github.adrianrevilla009.vivara.audit.domain.AuditEntry
import io.github.adrianrevilla009.vivara.audit.domain.Category
import io.github.adrianrevilla009.vivara.audit.domain.EntryId
import io.github.adrianrevilla009.vivara.audit.domain.RecordedActor
import io.github.adrianrevilla009.vivara.audit.domain.Target
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.kernel.id.UuidV7
import io.github.adrianrevilla009.vivara.platform.kernel.paging.PageSize
import io.github.adrianrevilla009.vivara.platform.privacy.PersonalData
import io.github.adrianrevilla009.vivara.platform.testing.containers.TestPostgres
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.autoconfigure.EnableAutoConfiguration
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.context.annotation.ComponentScan
import org.springframework.dao.DataAccessException
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import java.time.Instant

@SpringBootTest(classes = [JdbcEntriesTest.App::class])
class JdbcEntriesTest
    @Autowired
    constructor(
        private val work: TenantWork,
        private val entries: Entries,
        private val jdbc: JdbcTemplate,
        private val personal: PersonalData,
    ) {
        @EnableAutoConfiguration
        @ComponentScan
        class App

        private val tenant = TenantId.new()
        private val other = TenantId.new()

        private fun entry(owner: TenantId = tenant) =
            AuditEntry(
                EntryId(UuidV7.generate()),
                owner,
                Category.CHANGE,
                RecordedActor(ActorType.USER, "u-1"),
                "member.removed",
                Target("member", "m-1"),
                mapOf("role" to "\"quoted\" role"),
                Instant.parse("2026-01-01T10:00:00.123Z"),
            )

        private fun newest(
            tenant: TenantId,
            after: EntryId? = null,
            size: Int = 10,
        ) = work.run(tenant) { entries.newest(after, PageSize(size)) }

        @Test
        fun `an entry survives the database, once, and only its tenant sees it`() {
            val entry = entry()
            repeat(2) { work.run(tenant) { entries.append(entry) } }

            newest(tenant) shouldContainExactly listOf(entry)
            newest(other).shouldBeEmpty()
            shouldThrow<DataAccessException> { work.run(tenant) { entries.append(entry(other)) } }
        }

        @Test
        fun `pages go from new to old`() {
            val saved = List(3) { entry() }.sortedBy { it.id.toString() }
            work.run(tenant) { saved.forEach(entries::append) }

            newest(tenant, size = 2) shouldContainExactly listOf(saved[2], saved[1])
            newest(tenant, after = saved[1].id) shouldContainExactly listOf(saved[0])
        }

        @Test
        fun `a person gets what they did and what was done to them, in every tenant`() {
            val (ana, ben) = ActorId.new() to ActorId.new()
            val done =
                listOf(
                    entry().copy(actor = RecordedActor(ActorType.USER, "$ana")),
                    entry(other).copy(actor = RecordedActor(ActorType.USER, "$ben"), target = Target("person", "$ana")),
                    entry().copy(details = mapOf("personId" to "$ana")),
                    // As the tenant service writes about members.
                    entry().copy(details = mapOf("person" to "$ana", "role" to "TRAINER")),
                    entry().copy(actor = RecordedActor(ActorType.USER, "$ben")),
                )
            done.forEach { work.run(it.tenantId) { entries.append(it) } }

            val rows = mutableListOf<Pair<String, String>>()
            personal.export(ana) { section, json -> rows += section to json }

            rows.map { it.first } shouldContainExactly listOf("actions", "done", "done", "done")
            rows.forEach { (_, json) -> json shouldNotContain "$ben" }
        }

        @ParameterizedTest
        @ValueSource(
            strings = ["UPDATE audit_entry SET action = 'x'", "DELETE FROM audit_entry", "TRUNCATE audit_entry"],
        )
        fun `the database refuses to change history`(statement: String) {
            work.run(tenant) { entries.append(entry()) }

            shouldThrow<DataAccessException> { work.run(tenant) { jdbc.update(statement) } }
                .stackTraceToString() shouldContain "append only"
        }

        companion object {
            @JvmStatic
            @DynamicPropertySource
            fun properties(registry: DynamicPropertyRegistry) =
                TestPostgres.register { name, value -> registry.add(name, value) }
        }
    }
