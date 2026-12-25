package io.github.adrianrevilla009.vivara.identity.application

import io.github.adrianrevilla009.vivara.identity.domain.Consent
import io.github.adrianrevilla009.vivara.identity.domain.Decision
import io.github.adrianrevilla009.vivara.identity.domain.Erasure
import io.github.adrianrevilla009.vivara.identity.domain.ErasureId
import io.github.adrianrevilla009.vivara.identity.domain.Purpose
import io.github.adrianrevilla009.vivara.identity.domain.TextVersion
import io.github.adrianrevilla009.vivara.platform.kernel.Outcome
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.time.TimeSource
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import org.junit.jupiter.api.Test
import java.time.Instant
import java.util.UUID

class ManagePeopleTest {
    private val people = mutableSetOf<ActorId>()
    private val stored = mutableListOf<Decision>()
    private val events = mutableListOf<String>()
    private val ana = ActorId.new()

    private val erasures = MemoryErasures()
    private val manage =
        ManagePeople(
            object : Work {
                override fun <T : Any> asPerson(
                    person: ActorId,
                    work: () -> T,
                ) = work()

                override fun openErasures() = erasures.open()
            },
            people::add,
            object : Decisions {
                override fun add(decision: Decision) {
                    stored += decision
                }

                override fun latest(person: ActorId) =
                    stored.filter { it.person == person }.groupBy { it.purpose }.map { it.value.last() }
            },
            erasures,
            object : PeopleEvents {
                override fun registered(person: ActorId) {
                    events += "registered"
                }

                override fun decided(decision: Decision) {
                    events += "${decision.purpose} ${decision.granted}"
                }
            },
            TimeSource.system(),
        )

    private fun decide(
        purpose: Purpose,
        granted: Boolean,
        version: Int = 1,
    ) = manage.decide(ana, purpose, TextVersion(version), granted)

    private fun arrive() = manage.arrive(ana).shouldBeInstanceOf<Outcome.Success<List<Consent>>>().value

    private fun inForce() = arrive().filter { it.isInForce }.map { it.purpose }

    @Test
    fun `a person is registered once and has agreed to nothing yet`() {
        arrive().map { it.purpose to it.last } shouldContainExactly Purpose.entries.map { it to null }
        arrive()

        events shouldContainExactly listOf("registered")
    }

    @Test
    fun `a yes holds until it is withdrawn, and all of it stays on record`() {
        decide(Purpose.HEALTH_DATA, granted = true) shouldBe Outcome.success(Unit)
        inForce() shouldContainExactly listOf(Purpose.HEALTH_DATA)

        decide(Purpose.HEALTH_DATA, granted = false)
        inForce().shouldBeEmpty()
        stored.map { it.granted } shouldContainExactly listOf(true, false)
        events shouldContainExactly listOf("registered", "HEALTH_DATA true", "HEALTH_DATA false")
    }

    @Test
    fun `repeating a decision records nothing`() {
        repeat(2) { decide(Purpose.TERMS, granted = true) }
        repeat(2) { decide(Purpose.MARKETING, granted = false) }

        events shouldContainExactly listOf("registered", "TERMS true", "MARKETING false")
    }

    @Test
    fun `nobody decides about a text that does not exist yet`() {
        decide(Purpose.TERMS, granted = true, version = 2) shouldBe Outcome.failure(Refusal.OUTDATED_TEXT)
        stored.shouldBeEmpty()
        decide(Purpose.TERMS, granted = false, version = 2) shouldBe Outcome.failure(Refusal.OUTDATED_TEXT)
        stored.shouldBeEmpty()
    }

    @Test
    fun `whoever deletes their account does not come back with an old token`() {
        erasures.add(Erasure.begin(ErasureId(UUID.randomUUID()), ana, Instant.EPOCH))

        manage.arrive(ana) shouldBe Outcome.failure(Refusal.ERASED)
        decide(Purpose.TERMS, granted = true) shouldBe Outcome.failure(Refusal.ERASED)
        events.shouldBeEmpty()
    }
}
