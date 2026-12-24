package io.github.adrianrevilla009.vivara.identity.application

import io.github.adrianrevilla009.vivara.identity.domain.Erasure
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.testing.time.SteppableTimeSource
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant

class MemoryErasures : Erasures {
    private val stored = linkedMapOf<ActorId, Erasure>()

    override fun of(person: ActorId) = stored[person]

    override fun add(erasure: Erasure) {
        check(stored.put(erasure.person, erasure) == null)
    }

    override fun save(erasure: Erasure) {
        stored[erasure.person] = erasure
    }

    fun open() = stored.values.filter { it.finishedAt == null }
}

class EraseAccountsTest {
    private val time = SteppableTimeSource(Instant.parse("2026-12-24T12:00:00Z"))
    private val ana = ActorId.new()
    private val erasures = MemoryErasures()
    private val asked = mutableListOf<Int>()
    private val accounts =
        EraseAccounts(
            object : Work {
                override fun <T : Any> asPerson(
                    person: ActorId,
                    work: () -> T,
                ) = work()

                override fun openErasures() = erasures.open()
            },
            { true },
            erasures,
            { asked += it.round },
            setOf("booking", "tenant"),
            time,
        )

    private fun answer(vararg services: String) {
        val erasure = checkNotNull(erasures.of(ana))
        services.forEach { accounts.answered(ana, erasure.id, it, erasure.round) }
    }

    @Test
    fun `every service is asked in two rounds, and then it is over`() {
        repeat(2) { accounts.request(ana) }
        asked shouldContainExactly listOf(1)
        answer("booking", "tenant")
        accounts.goOn()
        asked shouldContainExactly listOf(1)

        time.advance(Erasure.PAUSE)
        accounts.goOn()
        asked shouldContainExactly listOf(1, 2)
        answer("booking")
        time.advance(Erasure.PAUSE)
        accounts.goOn()
        asked shouldContainExactly listOf(1, 2, 2) // tenant said nothing

        answer("tenant")
        time.advance(Erasure.PAUSE)
        accounts.goOn() shouldBe 0
        erasures.of(ana)?.finishedAt shouldBe time.now()
        erasures.open().shouldBeEmpty()
    }

    @Test
    fun `one that does not end is counted`() {
        accounts.request(ana)

        time.advance(Duration.ofDays(4))

        accounts.goOn() shouldBe 1
    }
}
