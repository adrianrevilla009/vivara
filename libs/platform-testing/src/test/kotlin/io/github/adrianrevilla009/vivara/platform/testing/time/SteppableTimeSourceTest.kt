package io.github.adrianrevilla009.vivara.platform.testing.time

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant

class SteppableTimeSourceTest {
    private val start = Instant.parse("2026-12-21T10:00:00Z")

    @Test
    fun `stays frozen until moved`() {
        val time = SteppableTimeSource(start)
        time.now() shouldBe start
        time.now() shouldBe start
        SteppableTimeSource().now() shouldBe Instant.parse("2026-01-01T00:00:00Z")
    }

    @Test
    fun `advances and jumps forward`() {
        val time = SteppableTimeSource(start)
        time.advance(Duration.ofMinutes(5)) shouldBe start.plusSeconds(300)
        time.set(start.plusSeconds(3600))
        time.now() shouldBe start.plusSeconds(3600)
    }

    @Test
    fun `refuses to move backwards`() {
        val time = SteppableTimeSource(start)
        shouldThrow<IllegalArgumentException> { time.advance(Duration.ofSeconds(-1)) }
        shouldThrow<IllegalArgumentException> { time.set(start.minusSeconds(1)) }
        time.now() shouldBe start
    }
}
