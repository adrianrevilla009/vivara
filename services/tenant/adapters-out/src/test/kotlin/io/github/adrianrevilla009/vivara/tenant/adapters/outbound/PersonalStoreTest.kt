package io.github.adrianrevilla009.vivara.tenant.adapters.outbound

import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.outbox.Outbox
import io.github.adrianrevilla009.vivara.platform.persistence.TenantTransaction
import io.github.adrianrevilla009.vivara.platform.privacy.ErasureAnswer
import io.github.adrianrevilla009.vivara.platform.privacy.PrivacyMessages
import io.github.adrianrevilla009.vivara.platform.testing.containers.PersonTraces
import io.github.adrianrevilla009.vivara.platform.testing.containers.TestPostgres
import io.github.adrianrevilla009.vivara.tenant.application.EraseMembers
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldNotContain
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.runs
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.autoconfigure.EnableAutoConfiguration
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import java.time.Instant
import java.util.UUID

@SpringBootTest(
    classes = [PersonalStoreTest.App::class],
    properties = [
        "spring.flyway.locations=classpath:db/platform,classpath:db/migration",
        "spring.main.web-application-type=none",
    ],
)
class PersonalStoreTest
    @Autowired
    constructor(
        jdbc: JdbcTemplate,
        transaction: TenantTransaction,
        outbox: Outbox,
    ) {
        @EnableAutoConfiguration(
            excludeName = ["io.github.adrianrevilla009.vivara.platform.security.SecurityAutoConfiguration"],
        )
        class App

        private val ana = ActorId.new()
        private val ben = ActorId.new()
        private val gym = TenantId.new()
        private val studio = TenantId.new()
        private val closed = mutableListOf<ActorId>()
        private val left = mutableListOf<Pair<TenantId, ActorId>>()
        private val members =
            mockk<EraseMembers> {
                every { closeAccount(capture(closed)) } just runs
                every { leave(any(), any()) } answers {
                    val (tenant, person) = firstArg<TenantId>() to secondArg<ActorId>()
                    transaction.execute(tenant) { jdbc.update("DELETE FROM member WHERE person_id = ?", person.value) }
                    left += tenant to person
                }
            }
        private val store = PersonalStore(jdbc, transaction, outbox, members)

        @Test
        fun `what is held about a person is exported, and nothing of it stays when they go`() {
            listOf(ana to gym, ben to studio).forEach { (person, tenant) ->
                PersonTraces.scatter(person.value, tenant.value, NOT_PEOPLE)
            }
            val sections = mutableSetOf<String>()
            store.export(ana) { section, json ->
                sections += section
                json shouldNotContain "$ben"
            }
            sections shouldBe setOf("memberships")
            val before = PersonTraces.of(ben.value)

            repeat(2) { round ->
                val answer = ErasureAnswer(UUID.randomUUID(), ana, "tenant", round + 1)
                store.erase(ana, PrivacyMessages.answer(UUID.randomUUID(), answer, Instant.now()))
            }

            PersonTraces.of(ana.value) shouldBe emptySet()
            PersonTraces.of(ben.value) shouldBe before
            left shouldBe listOf(gym to ana)
            closed shouldBe listOf(ana, ana)
        }

        companion object {
            @JvmStatic
            @AfterAll
            fun restore() = PersonTraces.restoreChecks()

            private val NOT_PEOPLE = emptySet<String>()

            @JvmStatic
            @DynamicPropertySource
            fun properties(registry: DynamicPropertyRegistry) =
                TestPostgres.register { name, value -> registry.add(name, value) }
        }
    }
