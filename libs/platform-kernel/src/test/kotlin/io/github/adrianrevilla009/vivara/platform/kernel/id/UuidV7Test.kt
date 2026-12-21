package io.github.adrianrevilla009.vivara.platform.kernel.id

import io.github.adrianrevilla009.vivara.platform.kernel.time.TimeSource
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldBeSortedWith
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.time.Instant
import java.util.Random
import java.util.UUID

class UuidV7Test {
    private val instant = Instant.parse("2026-12-21T10:15:30.123Z")

    @Test
    fun `sets version 7 and the RFC 9562 variant`() {
        val id = UuidV7.generate()
        id.version() shouldBe 7
        id.variant() shouldBe 2
    }

    @Test
    fun `encodes the creation millisecond`() {
        val id = UuidV7(TimeSource.fixed(instant)).next()
        UuidV7.instantOf(id) shouldBe instant
    }

    @Test
    fun `ids from later milliseconds sort after earlier ones`() {
        val ids =
            (0L..50L).map { offset ->
                UuidV7(TimeSource.fixed(instant.plusMillis(offset * 7))).next()
            }
        ids.map { it.toString() }.shouldBeSortedWith(naturalOrder())
    }

    @Test
    fun `generates unique ids within the same millisecond`() {
        val generator = UuidV7(TimeSource.fixed(instant), Random(42))
        val ids = List(10_000) { generator.next() }
        ids.toSet().size shouldBe ids.size
    }

    @Test
    fun `random bits never overwrite version or variant`() {
        val allOnes =
            object : Random() {
                override fun nextInt(): Int = -1

                override fun nextLong(): Long = -1L
            }
        val id = UuidV7(TimeSource.fixed(instant), allOnes).next()
        id.version() shouldBe 7
        id.variant() shouldBe 2
        UuidV7.instantOf(id) shouldBe instant
    }

    @Test
    fun `refuses timestamps outside the 48-bit range`() {
        shouldThrow<IllegalArgumentException> {
            UuidV7(TimeSource.fixed(Instant.ofEpochMilli(-1))).next()
        }
    }

    @Test
    fun `instantOf refuses other UUID versions`() {
        shouldThrow<IllegalArgumentException> { UuidV7.instantOf(UUID.randomUUID()) }
    }
}
