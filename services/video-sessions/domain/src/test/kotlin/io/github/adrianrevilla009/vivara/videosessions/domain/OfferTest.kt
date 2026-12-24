package io.github.adrianrevilla009.vivara.videosessions.domain

import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.collections.shouldNotContain
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.time.DayOfWeek
import java.time.Duration
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.util.UUID

internal fun label(text: String) = checkNotNull(Label.of(text))

internal fun person(name: String) = Person(ActorId(UUID.nameUUIDFromBytes(name.toByteArray())), label(name))

internal fun hours(
    day: DayOfWeek,
    from: String,
    to: String,
) = Hours(day, LocalTime.parse(from), LocalTime.parse(to))

class OfferTest {
    private val madrid = ZoneId.of("Europe/Madrid")

    private fun offer(
        vararg hours: Hours,
        pause: Long = 0,
        minutes: Long = 30,
    ) = Offer(
        person("Eva"),
        label("Nutrition"),
        Duration.ofMinutes(minutes),
        Duration.ofMinutes(pause),
        madrid,
        hours.toList(),
        emptyList(),
    )

    // A Monday, 08:00 in Madrid.
    private val now = Instant.parse("2027-01-11T07:00:00Z")

    private fun Offer.today(busy: List<Busy> = emptyList()) =
        slots(busy, now).filter { it < now + Duration.ofDays(1) }.map { "${it.atZone(madrid).toLocalTime()}" }

    @Test
    fun `slots fill the hours and leave a pause after each`() {
        offer(hours(DayOfWeek.MONDAY, "10:00", "11:45")).today() shouldContainExactly listOf("10:00", "10:30", "11:00")
        offer(hours(DayOfWeek.MONDAY, "10:00", "11:45"), pause = 15).today() shouldContainExactly
            listOf("10:00", "10:45")
    }

    @Test
    fun `nothing begins within the next hour or after four weeks`() {
        val slots = offer(hours(DayOfWeek.MONDAY, "08:00", "10:00")).slots(emptyList(), now)

        slots.first() shouldBe Instant.parse("2027-01-11T08:00:00Z")
        slots.last() shouldBe now + Offer.AHEAD
        slots.size shouldBe 2 + 3 * 4 + 1
    }

    @Test
    fun `what is taken is not offered, and neither is its pause`() {
        val taken = Busy(Instant.parse("2027-01-11T10:00:00Z"), Instant.parse("2027-01-11T10:30:00Z"))
        val morning = hours(DayOfWeek.MONDAY, "10:00", "13:00")

        offer(morning).today(listOf(taken)) shouldContainExactly listOf("10:00", "10:30", "11:30", "12:00", "12:30")
        // 10:40 would end at 11:10, 11:20 is free of the appointment but not of its pause.
        offer(morning, pause = 10).today(listOf(taken)) shouldContainExactly listOf("10:00", "12:00")
    }

    @Test
    fun `ten in the morning stays ten when the clocks change`() {
        val before = Instant.parse("2027-03-25T07:00:00Z")
        val slots = offer(hours(DayOfWeek.MONDAY, "10:00", "10:30")).slots(emptyList(), before)

        slots.first() shouldBe Instant.parse("2027-03-29T08:00:00Z") // summer time began the day before
        offer(hours(DayOfWeek.MONDAY, "10:00", "10:30")).slots(emptyList(), now) shouldContain
            Instant.parse("2027-01-18T09:00:00Z")
    }

    @Test
    fun `the night when clocks go forward has an hour less`() {
        val night = offer(hours(DayOfWeek.SUNDAY, "01:00", "04:00"), minutes = 60)

        val slots = night.slots(emptyList(), Instant.parse("2027-03-27T12:00:00Z"))

        slots.take(2) shouldContainExactly
            listOf(Instant.parse("2027-03-28T00:00:00Z"), Instant.parse("2027-03-28T01:00:00Z"))
        slots shouldNotContain Instant.parse("2027-03-28T02:00:00Z")
    }

    @Test
    fun `the night when clocks go back has an hour more`() {
        val night = offer(hours(DayOfWeek.SUNDAY, "01:00", "04:00"), minutes = 60)

        val slots = night.slots(emptyList(), Instant.parse("2027-10-30T12:00:00Z"))

        slots.take(4) shouldContainExactly
            listOf("30T23", "31T00", "31T01", "31T02").map { Instant.parse("2027-10-$it:00:00Z") }
    }

    @Test
    fun `without hours there are no slots`() {
        offer().slots(emptyList(), now).shouldBeEmpty()
    }

    @Test
    fun `an offer that makes no sense does not exist`() {
        val monday = hours(DayOfWeek.MONDAY, "10:00", "12:00")
        shouldThrow<IllegalArgumentException> { offer(monday, hours(DayOfWeek.MONDAY, "11:59", "13:00")) }
        shouldThrow<IllegalArgumentException> { offer(minutes = 9) }
        shouldThrow<IllegalArgumentException> { offer(minutes = 181) }
        shouldThrow<IllegalArgumentException> { offer(pause = 61) }
        shouldThrow<IllegalArgumentException> { hours(DayOfWeek.MONDAY, "10:00", "10:00") }
        offer(monday, hours(DayOfWeek.MONDAY, "12:00", "13:00"), hours(DayOfWeek.TUESDAY, "10:00", "12:00"))
            .hours.size shouldBe 3
    }
}
