package io.github.adrianrevilla009.vivara.booking.domain

import io.github.adrianrevilla009.vivara.booking.domain.BookingStatus.ATTENDED
import io.github.adrianrevilla009.vivara.booking.domain.BookingStatus.BOOKED
import io.github.adrianrevilla009.vivara.booking.domain.BookingStatus.CANCELLED
import io.github.adrianrevilla009.vivara.booking.domain.BookingStatus.LATE_CANCELLED
import io.github.adrianrevilla009.vivara.booking.domain.BookingStatus.MISSED
import io.github.adrianrevilla009.vivara.booking.domain.BookingStatus.WAITING
import io.github.adrianrevilla009.vivara.platform.kernel.Outcome
import io.github.adrianrevilla009.vivara.platform.kernel.getOrNull
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.UuidV7
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant

class RosterTest {
    private val start = Instant.parse("2026-06-10T16:00:00Z")
    private val rules = BookingRules(Duration.ofDays(7), Duration.ofHours(12), waitlist = 2)
    private val dayBefore = start - Duration.ofDays(1)
    private val hourBefore = start - Duration.ofHours(1)
    private val session = session(capacity = 2)

    private fun session(
        capacity: Int,
        status: SessionStatus = SessionStatus.SCHEDULED,
    ) = Plan
        .slot(
            capacity,
            rules,
        ).session(SessionId(UuidV7.generate()), start.atZone(Plan.MADRID).toLocalDate(), Plan.SIX)
        .copy(status = status)

    private fun request() = Request(BookingId(UuidV7.generate()), ActorId.new(), CheckInCode("ABCDEFGH"))

    private fun roster(
        vararg statuses: BookingStatus,
        session: ClassSession = this.session,
    ) = statuses
        .map {
            val wish = request()
            Booking(wish.id, session.id, wish.person, it, wish.code, dayBefore, rules.freeUntil(start))
        }.let { Roster(session, it) to it }

    private fun Outcome<RosterRefusal, Changed>.status() = getOrNull().shouldNotBeNull().booking.status

    private fun refused(reason: RosterRefusal) = Outcome.failure(reason)

    @Test
    fun `seats go first, then places in the waitlist, then nothing`() {
        roster(BOOKED).first.book(request(), dayBefore).status() shouldBe BOOKED
        roster(BOOKED, BOOKED).first.book(request(), dayBefore).status() shouldBe WAITING
        roster(BOOKED, BOOKED, WAITING, WAITING).first.book(request(), dayBefore) shouldBe refused(RosterRefusal.FULL)
        // Those who missed the class or left keep what they had: a seat, or nothing.
        roster(ATTENDED, MISSED).first.book(request(), dayBefore).status() shouldBe WAITING
        roster(CANCELLED, LATE_CANCELLED).first.book(request(), dayBefore).status() shouldBe BOOKED
    }

    @Test
    fun `nobody jumps the waitlist`() {
        roster(BOOKED, WAITING).first.book(request(), dayBefore).status() shouldBe WAITING
    }

    @Test
    fun `booking opens and closes on time`() {
        val roster = roster().first
        val opens = start - Duration.ofDays(7)

        roster.book(request(), opens - Duration.ofSeconds(1)) shouldBe refused(RosterRefusal.NOT_OPEN_YET)
        roster.book(request(), opens).status() shouldBe BOOKED
        roster.book(request(), start) shouldBe refused(RosterRefusal.STARTED)
        roster(session = session(2, SessionStatus.CANCELLED)).first.book(request(), dayBefore) shouldBe
            refused(RosterRefusal.CANCELLED)
    }

    @Test
    fun `one person has one place, and may come back after leaving`() {
        val (roster, bookings) = roster(BOOKED, CANCELLED)

        fun again(index: Int) = roster.book(request().copy(person = bookings[index].person), dayBefore)

        again(0) shouldBe refused(RosterRefusal.ALREADY_BOOKED)
        again(1).status() shouldBe BOOKED
    }

    @Test
    fun `staff add people outside the window but never above the seats`() {
        roster().first.addByStaff(request(), start - Duration.ofDays(20)).status() shouldBe BOOKED
        roster(BOOKED, WAITING).first.addByStaff(request(), start + Duration.ofMinutes(5)).status() shouldBe BOOKED
        roster(BOOKED, BOOKED).first.addByStaff(request(), dayBefore) shouldBe refused(RosterRefusal.FULL)
        roster().first.addByStaff(request(), session.endsAt) shouldBe refused(RosterRefusal.STARTED)
    }

    @Test
    fun `the first of the waitlist gets the seat of who cancels`() {
        val (roster, bookings) = roster(BOOKED, BOOKED, WAITING, WAITING)

        val changes = roster.cancel(bookings[0].id, dayBefore).getOrNull().shouldNotBeNull()

        changes.map { it.booking.id to it.change } shouldContainExactly
            listOf(bookings[0].id to BookingChange.CANCELLED, bookings[2].id to BookingChange.PROMOTED)
        changes.map { it.booking.revision } shouldContainExactly listOf(2L, 2L)
        changes[1].booking.status shouldBe BOOKED
        changes[1].booking.freeUntil shouldBe rules.freeUntil(start)
    }

    @Test
    fun `whoever moves up late has an hour to say no`() {
        val (roster, bookings) = roster(BOOKED, BOOKED, WAITING)
        val twoHoursBefore = start - Duration.ofHours(2)

        val (left, promoted) = roster.cancel(bookings[0].id, twoHoursBefore).getOrNull().shouldNotBeNull()

        left.booking.status shouldBe LATE_CANCELLED
        promoted.booking.freeUntil shouldBe hourBefore
        val next = Roster(session, listOf(promoted.booking))
        next
            .cancel(promoted.booking.id, hourBefore)
            .getOrNull()
            ?.single()
            ?.booking
            ?.status shouldBe CANCELLED
    }

    @Test
    fun `cancelling is free until the deadline, and from the waitlist always`() {
        val (roster, bookings) = roster(BOOKED, WAITING, CANCELLED)

        fun cancel(
            index: Int,
            at: Instant,
        ) = roster.cancel(bookings[index].id, at)

        cancel(0, rules.freeUntil(start)).getOrNull()?.first()?.change shouldBe BookingChange.CANCELLED
        cancel(0, hourBefore).getOrNull()?.first()?.change shouldBe BookingChange.LATE_CANCELLED
        cancel(1, hourBefore).getOrNull()?.single()?.change shouldBe BookingChange.CANCELLED
        cancel(0, start) shouldBe refused(RosterRefusal.STARTED)
        cancel(2, dayBefore) shouldBe refused(RosterRefusal.WRONG_STATE)
        roster.cancel(BookingId(UuidV7.generate()), dayBefore) shouldBe refused(RosterRefusal.NO_SUCH_BOOKING)
    }

    @Test
    fun `whoever has a seat attends, and a missed class can be corrected`() {
        val (roster, bookings) = roster(BOOKED, MISSED, WAITING)

        roster.attend(bookings[0].id, hourBefore).status() shouldBe ATTENDED
        roster.attend(bookings[1].id, start).status() shouldBe ATTENDED
        roster.attend(bookings[2].id, start) shouldBe refused(RosterRefusal.WRONG_STATE)
        roster.attend(bookings[0].id, start - Duration.ofMinutes(121)) shouldBe refused(RosterRefusal.TOO_EARLY)
        val (there, checkedIn) = roster(ATTENDED)
        there.attend(checkedIn[0].id, start) shouldBe refused(RosterRefusal.ALREADY_THERE)
        val (off, gone) = roster(BOOKED, session = session(2, SessionStatus.CANCELLED))
        off.attend(gone[0].id, start) shouldBe refused(RosterRefusal.CANCELLED)
    }

    @Test
    fun `closing the list tells who missed the class`() {
        val (roster, bookings) = roster(BOOKED, ATTENDED, WAITING)

        roster.complete(hourBefore) shouldBe refused(RosterRefusal.WRONG_STATE)
        roster.complete(start).getOrNull()?.map { it.booking.id to it.booking.status } shouldBe
            listOf(bookings[0].id to MISSED, bookings[2].id to CANCELLED)
        roster(session = session(2, SessionStatus.COMPLETED)).first.complete(start) shouldBe
            refused(RosterRefusal.WRONG_STATE)
    }

    @Test
    fun `moving up too late to say no is no strike`() {
        val (roster, bookings) = roster(BOOKED, BOOKED, WAITING)
        val promoted = roster.cancel(bookings[0].id, start - Duration.ofMinutes(5)).getOrNull().shouldNotBeNull()[1]

        val closed = Roster(session, listOf(promoted.booking)).complete(start)

        closed.getOrNull()?.map { it.booking.status } shouldBe listOf(CANCELLED)
    }

    @Test
    fun `calling a class off frees everybody`() {
        val changes =
            roster(BOOKED, WAITING, CANCELLED, ATTENDED)
                .first
                .callOff()
                .getOrNull()
                .shouldNotBeNull()

        changes.map { it.booking.status to it.change } shouldContainExactly
            List(3) { CANCELLED to BookingChange.CLASS_CANCELLED }
        roster(session = session(2, SessionStatus.CANCELLED)).first.callOff() shouldBe
            refused(RosterRefusal.WRONG_STATE)
        roster()
            .first
            .callOff()
            .getOrNull()
            .orEmpty()
            .shouldBeEmpty()
    }

    @Test
    fun `a code can be typed as people type`() {
        CheckInCode.parse(" k7mp-2xqt ")?.value shouldBe "K7MP2XQT"
        CheckInCode.parse("K7MP2XQ") shouldBe null
        CheckInCode.parse("K7MP2XQ0") shouldBe null
    }
}
