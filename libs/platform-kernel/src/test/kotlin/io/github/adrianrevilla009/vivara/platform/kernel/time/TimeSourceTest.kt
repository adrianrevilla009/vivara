package io.github.adrianrevilla009.vivara.platform.kernel.time

import io.kotest.matchers.comparables.shouldBeGreaterThanOrEqualTo
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.time.Clock
import java.time.Instant
import java.time.ZoneId

class TimeSourceTest {
    private val instant = Instant.parse("2026-12-21T10:15:30Z")

    @Test
    fun `fixed time source always returns the same instant`() {
        val time = TimeSource.fixed(instant)
        time.now() shouldBe instant
        time.now() shouldBe instant
    }

    @Test
    fun `adapts a java Clock whatever its zone`() {
        TimeSource.of(Clock.fixed(instant, ZoneId.of("Europe/Madrid"))).now() shouldBe instant
    }

    @Test
    fun `system time source follows the wall clock`() {
        val before = Instant.now()
        TimeSource.system().now() shouldBeGreaterThanOrEqualTo before
    }
}
