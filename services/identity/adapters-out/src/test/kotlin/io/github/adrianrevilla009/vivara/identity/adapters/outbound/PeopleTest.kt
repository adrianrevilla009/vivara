package io.github.adrianrevilla009.vivara.identity.adapters.outbound

import io.github.adrianrevilla009.vivara.identity.application.Decisions
import io.github.adrianrevilla009.vivara.identity.application.ErasureRequests
import io.github.adrianrevilla009.vivara.identity.application.Erasures
import io.github.adrianrevilla009.vivara.identity.application.People
import io.github.adrianrevilla009.vivara.identity.application.PeopleEvents
import io.github.adrianrevilla009.vivara.identity.application.Work
import io.github.adrianrevilla009.vivara.identity.domain.Decision
import io.github.adrianrevilla009.vivara.identity.domain.DecisionId
import io.github.adrianrevilla009.vivara.identity.domain.Erasure
import io.github.adrianrevilla009.vivara.identity.domain.ErasureId
import io.github.adrianrevilla009.vivara.identity.domain.Purpose
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.kernel.id.UuidV7
import io.github.adrianrevilla009.vivara.platform.testing.containers.TestPostgres
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.autoconfigure.EnableAutoConfiguration
import org.springframework.boot.kafka.autoconfigure.KafkaAutoConfiguration
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.context.annotation.ComponentScan
import org.springframework.dao.DataAccessException
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import java.time.Instant
import java.util.concurrent.CompletableFuture.supplyAsync

@Suppress("LongParameterList") // one per port under test
@SpringBootTest(
    classes = [PeopleTest.App::class],
    properties = ["spring.flyway.locations=classpath:db/platform,classpath:db/migration"],
)
class PeopleTest
    @Autowired
    constructor(
        private val work: Work,
        private val people: People,
        private val decisions: Decisions,
        private val events: PeopleEvents,
        private val erasures: Erasures,
        private val requests: ErasureRequests,
        private val jdbc: JdbcTemplate,
    ) {
        @EnableAutoConfiguration(
            exclude = [KafkaAutoConfiguration::class],
            excludeName = ["io.github.adrianrevilla009.vivara.platform.messaging.MessagingAutoConfiguration"],
        )
        @ComponentScan
        class App

        private val ana = ActorId.new()
        private val ben = ActorId.new()

        private fun decision(
            person: ActorId,
            purpose: Purpose,
            granted: Boolean = true,
        ) = Decision(
            DecisionId(UuidV7.generate()),
            person,
            purpose,
            purpose.currentVersion,
            granted,
            Instant.parse("2026-01-01T10:00:00.123Z"),
        )

        @Test
        fun `a person arrives once, even with several requests at a time`() {
            val arrivals = List(6) { supplyAsync { work.asPerson(ana) { people.arrive(ana) } } }

            arrivals.count { it.join() } shouldBe 1
        }

        @Test
        fun `the last decision for each purpose counts`() {
            val yes = decision(ana, Purpose.TERMS)
            val no = decision(ana, Purpose.HEALTH_DATA, granted = false)
            work.asPerson(ana) {
                people.arrive(ana)
                listOf(decision(ana, Purpose.HEALTH_DATA), yes, no).forEach(decisions::add)
            }

            work.asPerson(ana) { decisions.latest(ana) } shouldContainExactlyInAnyOrder listOf(yes, no)
        }

        @Test
        fun `nobody sees or writes what belongs to somebody else`() {
            work.asPerson(ana) {
                people.arrive(ana)
                decisions.add(decision(ana, Purpose.HEALTH_DATA))
            }

            work.asPerson(ben) {
                people.arrive(ben)
                decisions.latest(ana).shouldBeEmpty()
                jdbc.queryForObject("SELECT count(*) FROM person", Int::class.java) shouldBe 1
                jdbc.queryForList("SELECT 1 FROM decision").shouldBeEmpty()
                jdbc.update("UPDATE person SET registered_at = now() WHERE person_id = '$ana'") shouldBe 0
            }
            shouldThrow<DataAccessException> {
                work.asPerson(ben) { decisions.add(decision(ana, Purpose.MARKETING)) }
            }
            listOf("person", "decision").forEach { jdbc.queryForList("SELECT 1 FROM $it").shouldBeEmpty() }
        }

        @Test
        fun `a decision cannot be changed or removed`() {
            work.asPerson(ana) {
                people.arrive(ana)
                decisions.add(decision(ana, Purpose.TERMS))
            }

            for (change in listOf("UPDATE decision SET granted = false", "DELETE FROM decision", "TRUNCATE decision")) {
                shouldThrow<DataAccessException> { work.asPerson(ana) { jdbc.update(change) } }
            }
        }

        @Test
        fun `events are written with the change, for the platform`() {
            work.asPerson(ana) {
                events.registered(ana)
                events.decided(decision(ana, Purpose.TERMS))
                events.decided(decision(ana, Purpose.TERMS, granted = false))
            }
            TenantId.PLATFORM.toString() shouldBe "00000000-0000-0000-0000-000000000000"
        }

        @Test
        fun `an erasure is kept, found by the scheduler while it is open, and seen by nobody else`() {
            val at = Instant.parse("2026-12-24T10:00:00.123Z")
            val new = Erasure.begin(ErasureId(UuidV7.generate()), ana, at)
            work.asPerson(ana) {
                erasures.add(new)
                requests.ask(new)
            }
            val answered = new.copy(round = 2, askedAt = at.plusSeconds(1), answered = setOf("booking", "tenant"))

            work.asPerson(ana) { erasures.save(answered) }

            work.openErasures().filter { it.person == ana } shouldContainExactly listOf(answered)
            work.asPerson(ben) { listOfNotNull(erasures.of(ana)) }.shouldBeEmpty()
            work.asPerson(ana) { erasures.save(answered.copy(finishedAt = at)) }
            work.openErasures().filter { it.person == ana }.shouldBeEmpty()
            work.asPerson(ana) { checkNotNull(erasures.of(ana)) }.finishedAt shouldBe at
        }

        companion object {
            @JvmStatic
            @DynamicPropertySource
            fun properties(registry: DynamicPropertyRegistry) =
                TestPostgres.register { name, value -> registry.add(name, value) }
        }
    }
