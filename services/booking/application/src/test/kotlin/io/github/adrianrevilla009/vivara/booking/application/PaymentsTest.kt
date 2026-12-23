package io.github.adrianrevilla009.vivara.booking.application

import io.github.adrianrevilla009.vivara.booking.domain.BookingChange
import io.github.adrianrevilla009.vivara.booking.domain.BookingId
import io.github.adrianrevilla009.vivara.booking.domain.BookingStatus
import io.github.adrianrevilla009.vivara.booking.domain.CreditAction.PAY
import io.github.adrianrevilla009.vivara.booking.domain.CreditAction.RELEASE
import io.github.adrianrevilla009.vivara.booking.domain.PaymentAnswer
import io.github.adrianrevilla009.vivara.booking.domain.SessionId
import io.github.adrianrevilla009.vivara.platform.kernel.Outcome
import io.github.adrianrevilla009.vivara.platform.kernel.context.RequestContext
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.time.Duration

/** Every point at which the saga of a paid booking can fail, and what is made good. */
class PaymentsTest {
    private val gym = Gym()
    private val ana = gym.somebody()
    private val ben = gym.somebody()

    private fun book(
        session: SessionId,
        who: RequestContext = ana,
    ): BookingId = with(gym) { book.book(who, key(), session).got() }

    private fun answer(
        booking: BookingId,
        answer: PaymentAnswer,
    ) = gym.settle.answer(gym.tenant, booking, answer)

    private fun status(booking: BookingId) = gym.bookings.getValue(booking).status

    @Test
    fun `a class without a price asks nobody for credits`() {
        val booking = book(gym.tomorrow())
        status(booking) shouldBe BookingStatus.BOOKED
        gym.book.cancel(ana, booking)
        gym.asked.shouldBeEmpty()
    }

    @Test
    fun `a paid seat is booked once the credits are taken, and only that is announced as booked`() {
        val booking = book(gym.tomorrow(credits = 2))
        status(booking) shouldBe BookingStatus.PAYING
        gym.asked shouldContainExactly listOf(Triple(booking, PAY, 2))
        repeat(2) { answer(booking, PaymentAnswer.PAID) }
        status(booking) shouldBe BookingStatus.BOOKED
        gym.events.map { it.change } shouldContainExactly listOf(BookingChange.PAYING, BookingChange.BOOKED)
        gym.events.map { it.booking.revision } shouldContainExactly listOf(1L, 2L)
    }

    @Test
    fun `without enough credits the seat goes to the next in line, who pays in turn`() {
        val class1 = gym.tomorrow(capacity = 1, credits = 1)
        val first = book(class1)
        val second = book(class1, ben)
        status(second) shouldBe BookingStatus.WAITING

        answer(first, PaymentAnswer.NOT_ENOUGH)

        status(first) shouldBe BookingStatus.DECLINED
        status(second) shouldBe BookingStatus.PAYING
        gym.asked shouldContainExactly listOf(Triple(first, PAY, 1), Triple(second, PAY, 1))
        answer(second, PaymentAnswer.PAID)
        gym.events.last().change shouldBe BookingChange.PROMOTED
        // Who was declined may try again.
        status(book(class1)) shouldBe BookingStatus.WAITING
    }

    @Test
    fun `when billing does not answer, the seat is given back and so are credits taken later`() {
        val booking = book(gym.tomorrow(capacity = 1, credits = 1))
        gym.time.advance(SettlePayments.PATIENCE)
        gym.settle.giveUp()
        status(booking) shouldBe BookingStatus.PAYING
        gym.time.advance(Duration.ofSeconds(1))
        repeat(2) { gym.settle.giveUp() }

        status(booking) shouldBe BookingStatus.DECLINED
        gym.asked shouldContainExactly listOf(Triple(booking, PAY, 1), Triple(booking, RELEASE, 1))
        answer(booking, PaymentAnswer.PAID)
        status(booking) shouldBe BookingStatus.DECLINED
    }

    @Test
    fun `who cancels while paying gets the credits back, whichever comes first`() {
        val booking = book(gym.tomorrow(credits = 1))
        gym.time.advance(Duration.ofSeconds(1))
        gym.book.cancel(ana, booking) shouldBe Outcome.success(Unit)
        answer(booking, PaymentAnswer.PAID)
        status(booking) shouldBe BookingStatus.CANCELLED
        gym.asked.last() shouldBe Triple(booking, RELEASE, 1)
    }

    @Test
    fun `cancelling in time gives credits back, cancelling late does not`() {
        val session = gym.tomorrow(credits = 1)
        val early = book(session).also { answer(it, PaymentAnswer.PAID) }
        gym.book.cancel(ana, early)
        gym.asked.last() shouldBe Triple(early, RELEASE, 1)

        val late = book(session, ben).also { answer(it, PaymentAnswer.PAID) }
        gym.time.advance(Duration.ofHours(20))
        gym.book.cancel(ben, late)
        status(late) shouldBe BookingStatus.LATE_CANCELLED
        gym.asked.last() shouldBe Triple(late, PAY, 1)
    }

    @Test
    fun `a class that is called off gives everybody their credits back`() {
        val session = gym.tomorrow(capacity = 2, credits = 1)
        val paid = book(session).also { answer(it, PaymentAnswer.PAID) }
        val paying = book(session, ben)
        book(session, gym.somebody())
        gym.asked.clear()

        gym.run.callOff(gym.staff, session)

        gym.asked shouldContainExactly listOf(Triple(paid, RELEASE, 1), Triple(paying, RELEASE, 1))
    }

    @Test
    fun `closing the class list keeps the credits of who missed it and frees who never paid`() {
        val session = gym.tomorrow(capacity = 2, credits = 1)
        val missed = book(session).also { answer(it, PaymentAnswer.PAID) }
        val paying = book(session, ben)
        gym.asked.clear()
        gym.time.advance(Duration.ofHours(30))

        gym.run.complete(gym.staff, session)

        listOf(missed, paying).map(::status) shouldContainExactly listOf(BookingStatus.MISSED, BookingStatus.CANCELLED)
        gym.asked shouldContainExactly listOf(Triple(paying, RELEASE, 1))
    }

    @Test
    fun `while billing is away the waiting list keeps its turn`() {
        val session = gym.tomorrow(capacity = 1, credits = 1)
        val first = book(session)
        val second = book(session, ben)
        val third = book(session, gym.somebody())
        repeat(5) {
            gym.time.advance(SettlePayments.PATIENCE + Duration.ofSeconds(1))
            gym.settle.giveUp()
        }
        listOf(first, second, third).map(::status) shouldContainExactly
            listOf(BookingStatus.DECLINED, BookingStatus.PAYING, BookingStatus.WAITING)
        gym.asked.last() shouldBe Triple(second, PAY, 1)

        answer(second, PaymentAnswer.PAID)
        status(second) shouldBe BookingStatus.BOOKED
    }

    @Test
    fun `whoever moved up but never paid has no seat once the class begins`() {
        val session = gym.tomorrow(capacity = 1, credits = 1)
        val first = book(session)
        val second = book(session, ben)
        answer(first, PaymentAnswer.NOT_ENOUGH)
        gym.time.advance(Duration.ofHours(31))
        gym.settle.giveUp()
        status(second) shouldBe BookingStatus.DECLINED
        gym.asked.last() shouldBe Triple(second, RELEASE, 1)
    }

    @Test
    fun `a booking that cannot be settled does not keep the others`() {
        val broken = book(gym.tomorrow(credits = 1))
        val other = book(gym.tomorrow(credits = 1))
        gym.time.advance(SettlePayments.PATIENCE + Duration.ofSeconds(1))
        gym.broken = broken
        gym.settle.giveUp()
        gym.failed shouldContainExactly listOf(broken)
        status(broken) shouldBe BookingStatus.PAYING
        status(other) shouldBe BookingStatus.DECLINED
    }

    @Test
    fun `nobody moves up into a class that has begun`() {
        val session = gym.tomorrow(capacity = 1, credits = 1)
        val paying = book(session)
        val waiting = book(session, ben)
        gym.time.advance(Duration.ofHours(31))
        gym.settle.giveUp()
        listOf(paying, waiting).map(::status) shouldContainExactly
            listOf(BookingStatus.DECLINED, BookingStatus.WAITING)
    }
}
