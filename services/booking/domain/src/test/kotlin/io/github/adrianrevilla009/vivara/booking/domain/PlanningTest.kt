package io.github.adrianrevilla009.vivara.booking.domain

import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.UuidV7
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.time.DayOfWeek
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime

class PlanningTest {
    private fun day(text: String) = LocalDate.parse(text)

    private fun weekly(
        from: String = "2026-01-01",
        until: String? = null,
    ) = WeeklyClass(
        WeeklyClassId(UuidV7.generate()),
        Plan.slot(),
        DayOfWeek.WEDNESDAY,
        Plan.SIX,
        day(from),
        until?.let(::day),
    )

    private fun start(
        date: String,
        time: LocalTime = Plan.SIX,
    ) = Plan.slot().session(SessionId(UuidV7.generate()), day(date), time).startsAt

    @Test
    fun `a class keeps its local time when the clocks change`() {
        start("2026-10-21") shouldBe Instant.parse("2026-10-21T16:00:00Z")
        start("2026-10-28") shouldBe Instant.parse("2026-10-28T17:00:00Z")
        // 02:30 does not exist on 29 March 2026, and comes twice on 25 October.
        start("2026-03-29", LocalTime.of(2, 30)) shouldBe Instant.parse("2026-03-29T01:30:00Z")
        start("2026-10-25", LocalTime.of(2, 30)) shouldBe Instant.parse("2026-10-25T00:30:00Z")
    }

    @Test
    fun `a class has the seats of its type or its room, whichever is less`() {
        val date = day("2026-06-10")

        Plan
            .slot(10, room = 8)
            .session(SessionId(UuidV7.generate()), date, Plan.SIX)
            .capacity.value shouldBe 8
        val session = Plan.slot(10, room = 20).session(SessionId(UuidV7.generate()), date, Plan.SIX)
        session.capacity.value shouldBe 10
        session.endsAt shouldBe session.startsAt + Duration.ofHours(1)
        session.date shouldBe date
    }

    @Test
    fun `a weekly class falls on its day, within its period, not on closed days`() {
        val first = day("2026-06-01")
        val last = day("2026-06-30")

        weekly().dates(first, last, setOf(day("2026-06-10"))) shouldContainExactly
            listOf(day("2026-06-03"), day("2026-06-17"), day("2026-06-24"))
        weekly(from = "2026-06-04", until = "2026-06-17").dates(first, last, emptySet()) shouldContainExactly
            listOf(day("2026-06-10"), day("2026-06-17"))
        weekly().dates(day("2026-06-03"), day("2026-06-03"), emptySet()) shouldContainExactly listOf(day("2026-06-03"))
        weekly(until = "2026-05-01").dates(first, last, emptySet()).shouldBeEmpty()
        shouldThrow<IllegalArgumentException> { weekly(until = "2025-12-31") }
    }

    @Test
    fun `values out of range are refused`() {
        val rules = Plan.slot().type.rules
        listOf<() -> Any>(
            { rules.copy(opensBefore = Duration.ofDays(29)) },
            { rules.copy(opensBefore = Duration.ofMinutes(59)) },
            { rules.copy(cancelBefore = Duration.ofHours(73)) },
            { rules.copy(waitlist = 101) },
            { rules.copy(waitlist = -1) },
            { Plan.slot().type.copy(length = Duration.ofMinutes(4)) },
            { Policy(0, 0) },
            { Policy(1, 101) },
            { Plan.slot().let { it.copy(room = Plan.slot().room) } },
        ).forEach { shouldThrow<IllegalArgumentException> { it() } }
        listOf(0, 501).map(Capacity::of) shouldBe listOf(null, null)
        listOf(" ", "x".repeat(81), "a\u0000").map(Label::of) shouldBe listOf(null, null, null)
        Label.of(" Sala 1 ")?.value shouldBe "Sala 1"
        listOf("Europe/Madrid", "+02:00", "Nowhere", "").map { timeZoneOf(it)?.id } shouldBe
            listOf("Europe/Madrid", null, null, null)
    }

    @Test
    fun `strikes stop somebody only where they are counted`() {
        Policy(5, strikes = 3).isBarred(2) shouldBe false
        Policy(5, strikes = 3).isBarred(3) shouldBe true
        Policy(5, strikes = 0).isBarred(9) shouldBe false
    }

    @Test
    fun `ids have one text form`() {
        val id = UuidV7.generate()
        listOf(
            "${LocationId.parse("$id")}",
            "${RoomId.parse("$id")}",
            "${ClassTypeId.parse("$id")}",
            "${WeeklyClassId.parse("$id")}",
            "${SessionId.parse("$id")}",
            "${BookingId.parse("$id")}",
        ).toSet() shouldBe setOf("$id")
    }

    @Test
    fun `weekly classes clash when they share a room or an instructor, a time and a week`() {
        val slot = Plan.slot()
        val monday = LocalDate.of(2026, 6, 1)

        fun weekly(
            slot: Slot,
            day: DayOfWeek = DayOfWeek.MONDAY,
            time: LocalTime = Plan.SIX,
        ) = WeeklyClass(WeeklyClassId(UuidV7.generate()), slot, day, time, monday, null)
        val eva = Instructor(ActorId.new(), Plan.label("Eva"))
        val first = weekly(slot.copy(instructor = eva))

        first.clashes(weekly(slot)) shouldBe true
        first.clashes(weekly(Plan.slot().copy(instructor = eva))) shouldBe true
        first.clashes(weekly(Plan.slot())) shouldBe false
        first.clashes(weekly(slot, time = Plan.SIX.plusMinutes(59))) shouldBe true
        first.clashes(weekly(slot, time = Plan.SIX.minusMinutes(59))) shouldBe true
        first.clashes(weekly(slot, time = Plan.SIX.plusHours(1))) shouldBe false
        first.clashes(weekly(slot, DayOfWeek.TUESDAY)) shouldBe false
        first.copy(until = monday).clashes(weekly(slot).copy(from = monday.plusDays(1))) shouldBe false
        val night = weekly(slot, DayOfWeek.SUNDAY, LocalTime.of(23, 30))
        night.clashes(weekly(slot, time = LocalTime.MIDNIGHT)) shouldBe true
        night.clashes(weekly(slot, time = LocalTime.of(0, 30))) shouldBe false
    }
}
