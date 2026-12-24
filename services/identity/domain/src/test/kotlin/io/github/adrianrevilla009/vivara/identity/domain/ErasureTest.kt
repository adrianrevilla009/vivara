package io.github.adrianrevilla009.vivara.identity.domain

import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant
import java.util.UUID

class ErasureTest {
    private val noon = Instant.parse("2026-12-24T12:00:00Z")
    private val services = setOf("booking", "tenant")
    private val new = Erasure.begin(ErasureId(UUID.randomUUID()), ActorId.new(), noon)
    private val hour = Erasure.PAUSE

    @Test
    fun `it ends after two rounds in which every service answered`() {
        val first = new.answered("booking", 1).answered("tenant", 1)
        first.next(services, noon + hour - Duration.ofSeconds(1)) shouldBe null

        val second = checkNotNull(first.next(services, noon + hour))
        second shouldBe new.copy(round = 2, askedAt = noon + hour)
        // An answer to the first round that comes late says nothing about the second.
        second.answered("booking", 1) shouldBe second

        val end = noon + hour + hour
        val finished = second.answered("booking", 2).answered("tenant", 2).next(services, end)
        finished?.finishedAt shouldBe end
        finished?.next(services, end + hour) shouldBe null
    }

    @Test
    fun `services are asked again while one of them says nothing`() {
        val waiting = new.answered("booking", 1)

        waiting.next(services, noon + hour) shouldBe waiting.copy(askedAt = noon + hour)
    }

    @Test
    fun `it is late after three days`() {
        val later = noon + Duration.ofDays(3).plusSeconds(1)

        new.isLate(noon + Duration.ofDays(3)) shouldBe false
        new.isLate(later) shouldBe true
        new.copy(finishedAt = noon).isLate(later) shouldBe false
    }
}
