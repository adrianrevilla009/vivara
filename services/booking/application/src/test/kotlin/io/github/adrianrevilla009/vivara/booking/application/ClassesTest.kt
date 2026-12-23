package io.github.adrianrevilla009.vivara.booking.application

import io.github.adrianrevilla009.vivara.booking.domain.BookingChange
import io.github.adrianrevilla009.vivara.booking.domain.BookingId
import io.github.adrianrevilla009.vivara.booking.domain.BookingStatus
import io.github.adrianrevilla009.vivara.booking.domain.CheckInCode
import io.github.adrianrevilla009.vivara.booking.domain.Policy
import io.github.adrianrevilla009.vivara.booking.domain.SessionId
import io.github.adrianrevilla009.vivara.platform.kernel.Outcome
import io.github.adrianrevilla009.vivara.platform.kernel.context.Actor
import io.github.adrianrevilla009.vivara.platform.kernel.context.RequestContext
import io.github.adrianrevilla009.vivara.platform.kernel.id.UuidV7
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.LocalTime

class ClassesTest {
    private val gym = Gym()
    private val ana = gym.somebody()
    private val ben = gym.somebody()

    private fun refused(reason: Refusal) = Outcome.failure(reason)

    private fun RequestContext.book(session: SessionId) = gym.book.book(this, gym.key(), session)

    private fun RequestContext.booked(session: SessionId): BookingId = with(gym) { book(session).got() }

    private fun BookingId.status() = gym.bookings.getValue(this).status

    private fun RequestContext.id() = (actor as Actor.User).id

    @Test
    fun `somebody books, sees the class and cancels it`() {
        val yoga = gym.tomorrow()
        val booking = ana.booked(yoga)

        val seen = with(gym) { book.session(ana, yoga).got() }
        seen.taken shouldBe 1
        seen.mine?.id shouldBe booking
        gym.book
            .session(ben, yoga)
            .let { with(gym) { it.got() } }
            .mine shouldBe null
        gym.book.mine(ana).map { it.session.id } shouldContainExactly listOf(yoga)

        gym.book.cancel(ana, booking) shouldBe Outcome.success(Unit)
        booking.status() shouldBe BookingStatus.CANCELLED
        gym.events.map { it.change } shouldContainExactly listOf(BookingChange.BOOKED, BookingChange.CANCELLED)
    }

    @Test
    fun `a repeated request books once`() {
        val yoga = gym.tomorrow()
        val key = gym.key()

        gym.book.book(ana, key, yoga) shouldBe gym.book.book(ana, key, yoga)
        gym.book.book(ben, key, yoga) shouldBe refused(Refusal.KEY_REUSED)
        gym.events shouldHaveSize 1
    }

    @Test
    fun `the waitlist moves when somebody cancels`() {
        val yoga = gym.tomorrow(capacity = 1)
        val first = ana.booked(yoga)
        val second = ben.booked(yoga)
        second.status() shouldBe BookingStatus.WAITING

        gym.book.cancel(ana, first)

        second.status() shouldBe BookingStatus.BOOKED
        gym.events.last().change shouldBe BookingChange.PROMOTED
    }

    @Test
    fun `nobody touches the booking of somebody else`() {
        val booking = ana.booked(gym.tomorrow())

        gym.book.cancel(ben, booking) shouldBe refused(Refusal.NOT_FOUND)
        gym.run.remove(ben, booking) shouldBe refused(Refusal.NOT_ALLOWED)
        ana.book(SessionId(UuidV7.generate())) shouldBe refused(Refusal.NOT_FOUND)
        gym.book.session(ana, SessionId(UuidV7.generate())) shouldBe refused(Refusal.NOT_FOUND)
    }

    @Test
    fun `only so many classes can be booked ahead`() {
        gym.keep.setPolicy(gym.staff, Policy(mostUpcoming = 1, strikes = 0))
        val room = gym.room()
        ana.booked(gym.tomorrow(room = room))

        ana.book(gym.tomorrow(room = room, time = LocalTime.of(20, 0))) shouldBe refused(Refusal.TOO_MANY_BOOKINGS)
    }

    @Test
    fun `strikes stop somebody for thirty days`() {
        gym.keep.setPolicy(gym.staff, Policy(mostUpcoming = 5, strikes = 1))
        val room = gym.room()
        val yoga = gym.tomorrow(room = room)
        val booking = ana.booked(yoga)
        gym.time.advance(Duration.ofHours(29))
        gym.book.cancel(ana, booking)
        booking.status() shouldBe BookingStatus.LATE_CANCELLED

        val late = gym.tomorrow(room = room, time = LocalTime.of(22, 0))
        ana.book(late) shouldBe refused(Refusal.BARRED)
        ben.booked(late)
        gym.time.advance(Duration.ofDays(31))
        ana.book(late) shouldBe refused(Refusal.STARTED)
    }

    @Test
    fun `whoever leaves the tenant leaves the classes`() {
        val yoga = gym.tomorrow(capacity = 1)
        val hers = ana.booked(yoga)
        val his = ben.booked(yoga)

        val left = gym.time.now()
        repeat(2) { gym.book.follow(gym.tenant, ana.id(), here = false, left) }

        hers.status() shouldBe BookingStatus.CANCELLED
        his.status() shouldBe BookingStatus.BOOKED
        gym.events shouldHaveSize 4
        // The token still works for some minutes.
        ana.book(yoga) shouldBe refused(Refusal.NOT_ALLOWED)
        gym.run.add(gym.staff, gym.key(), yoga, ana.id()) shouldBe refused(Refusal.NOT_A_MEMBER)
    }

    @Test
    fun `old news about somebody who came back changes nothing`() {
        val left = gym.time.now()
        gym.book.follow(gym.tenant, ana.id(), here = false, left)
        gym.time.advance(Duration.ofMinutes(1))
        gym.book.follow(gym.tenant, ana.id(), here = true, gym.time.now())
        val booking = ana.booked(gym.tomorrow())

        gym.book.follow(gym.tenant, ana.id(), here = false, left)

        booking.status() shouldBe BookingStatus.BOOKED
    }

    @Test
    fun `a missed class is a strike too`() {
        gym.keep.setPolicy(gym.staff, Policy(mostUpcoming = 5, strikes = 1))
        val room = gym.room()
        val yoga = gym.tomorrow(room = room)
        val late = gym.tomorrow(room = room, time = LocalTime.of(22, 0))
        ana.booked(yoga)
        gym.time.advance(Duration.ofHours(31))
        gym.run.complete(gym.staff, yoga)

        ana.book(late) shouldBe refused(Refusal.BARRED)
    }

    @Test
    fun `staff run a class from the list to its end`() {
        val yoga = gym.tomorrow(capacity = 3)
        val hers = ana.booked(yoga)
        val his = ben.booked(yoga)
        val code = gym.bookings.getValue(hers).code
        gym.run.checkIn(gym.staff, code) shouldBe refused(Refusal.TOO_EARLY)
        gym.run.attend(gym.staff, hers) shouldBe refused(Refusal.TOO_EARLY)
        gym.time.advance(Duration.ofHours(29))

        with(gym) { run.checkIn(gym.staff, code).got() }.id shouldBe hers
        gym.run.checkIn(gym.staff, code) shouldBe refused(Refusal.ALREADY_THERE)
        gym.run.checkIn(gym.staff, CheckInCode("ZZZZZZZZ")) shouldBe refused(Refusal.NOT_FOUND)
        val walkIn = with(gym) { run.add(staff, key(), yoga, somebody().id()).got() }
        gym.run.attend(gym.staff, walkIn) shouldBe Outcome.success(Unit)
        gym.time.advance(Duration.ofHours(2))
        gym.run.checkIn(gym.staff, gym.bookings.getValue(his).code) shouldBe refused(Refusal.STARTED)
        gym.run.complete(gym.staff, yoga) shouldBe Outcome.success(Unit)

        with(gym) { run.list(gym.staff, yoga).got() }.bookings.map { it.status } shouldContainExactly
            listOf(BookingStatus.ATTENDED, BookingStatus.MISSED, BookingStatus.ATTENDED)
        gym.trail shouldContainExactly listOf("booking.added", "booking.attended", "class.completed")
    }

    @Test
    fun `staff take people off and call classes off`() {
        val yoga = gym.tomorrow()
        val hers = ana.booked(yoga)
        val his = ben.booked(yoga)

        gym.run.remove(gym.staff, hers) shouldBe Outcome.success(Unit)
        gym.run.callOff(gym.staff, yoga) shouldBe Outcome.success(Unit)

        gym.events
            .last()
            .booking.id shouldBe his
        gym.events.last().change shouldBe BookingChange.CLASS_CANCELLED
        gym.run.callOff(gym.staff, yoga) shouldBe refused(Refusal.WRONG_STATE)
        gym.trail shouldContainExactly listOf("booking.removed", "class.cancelled")
        ana.book(yoga) shouldBe refused(Refusal.CLASS_CANCELLED)
    }

    @Test
    fun `clients do nothing that staff do`() {
        val yoga = gym.tomorrow()
        val anybody = BookingId(UuidV7.generate())

        listOf(
            gym.run.list(ana, yoga),
            gym.run.add(ana, gym.key(), yoga, ben.id()),
            gym.run.attend(ana, anybody),
            gym.run.checkIn(ana, CheckInCode("ZZZZZZZZ")),
            gym.run.complete(ana, yoga),
            gym.run.callOff(ana, yoga),
        ).toSet() shouldBe setOf(refused(Refusal.NOT_ALLOWED))
        gym.run.list(gym.staff, SessionId(UuidV7.generate())) shouldBe refused(Refusal.NOT_FOUND)
    }
}
