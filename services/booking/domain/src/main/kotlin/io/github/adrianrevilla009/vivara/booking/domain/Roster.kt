package io.github.adrianrevilla009.vivara.booking.domain

import io.github.adrianrevilla009.vivara.platform.kernel.Outcome
import io.github.adrianrevilla009.vivara.platform.kernel.flatMap
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import java.time.Duration
import java.time.Instant

enum class BookingStatus {
    /** Has a seat for as long as it takes to pay for it. */
    PAYING,
    BOOKED,
    WAITING,
    CANCELLED,

    /** Too late to be free: a strike. */
    LATE_CANCELLED,
    ATTENDED,

    /** Did not come: a strike. */
    MISSED,

    /** The credits did not suffice, or nobody answered in time. */
    DECLINED,
    ;

    val takesSeat get() = this == PAYING || this == BOOKED || this == ATTENDED || this == MISSED
    val isOpen get() = this == PAYING || this == BOOKED || this == WAITING
}

/** What happened to a booking; its status alone does not say why. */
enum class BookingChange {
    BOOKED,
    WAITING,

    /** From the waitlist to a seat. */
    PROMOTED,
    PAYING,
    DECLINED,
    CANCELLED,
    LATE_CANCELLED,
    CLASS_CANCELLED,
    ATTENDED,
    MISSED,
}

/** What a change means for the credits of the person. */
enum class CreditAction {
    /** Take them, and say whether there were enough. */
    PAY,

    /** They are needed no more. Final, also for a payment that is still under way. */
    RELEASE,
}

/** What became of the credits somebody was asked for. */
enum class PaymentAnswer { PAID, NOT_ENOUGH, NONE_IN_TIME }

/** What a person says or shows at the door. */
@JvmInline
value class CheckInCode(
    val value: String,
) {
    init {
        require(FORMAT.matches(value)) { "No check-in code" }
    }

    /** In two halves, which are easier to read out. */
    val spoken: String get() = value.chunked(LENGTH / 2).joinToString("-")

    override fun toString(): String = value

    companion object {
        /** Without letters and digits that look alike. */
        const val ALPHABET = "23456789ABCDEFGHJKMNPQRSTUVWXYZ"
        const val LENGTH = 8
        private val FORMAT = Regex("[$ALPHABET]{$LENGTH}")

        /** Null when [text] is none; small letters, spaces and dashes are fine. */
        fun parse(text: String): CheckInCode? =
            text
                .filterNot { it == ' ' || it == '-' }
                .uppercase()
                .takeIf(FORMAT::matches)
                ?.let(::CheckInCode)
    }
}

data class Booking(
    val id: BookingId,
    val session: SessionId,
    val person: ActorId,
    val status: BookingStatus,
    val code: CheckInCode,
    /** Its place in the waitlist follows from it: who asked first moves up first. */
    val bookedAt: Instant,
    /** Cancelling later is a strike. */
    val freeUntil: Instant,
    /** Counts changes; the highest is the truth. */
    val revision: Long = 1,
    /** When its credits were asked for; null while nothing is to be paid. */
    val payingSince: Instant? = null,
    /** Came from the waitlist, which the person hears once the seat is theirs. */
    val movedUp: Boolean = false,
) {
    internal fun become(status: BookingStatus) = copy(status = status, revision = revision + 1)
}

enum class RosterRefusal {
    NOT_OPEN_YET,
    STARTED,
    CANCELLED,
    ALREADY_BOOKED,
    FULL,
    NO_SUCH_BOOKING,
    WRONG_STATE,
    TOO_EARLY,
    ALREADY_THERE,
}

/** A booking after a change, and what happened to it. */
data class Changed(
    val booking: Booking,
    val change: BookingChange,
    val credits: CreditAction? = null,
)

/** Who wants a seat, with the id and the code the booking gets. */
data class Request(
    val id: BookingId,
    val person: ActorId,
    val code: CheckInCode,
)

/**
 * A class with everybody who booked it. Whoever changes it holds the lock of its
 * session, so [bookings] is all there is.
 */
class Roster(
    val session: ClassSession,
    /** In the order they were made. */
    private val bookings: List<Booking>,
) {
    val taken: Int get() = bookings.count { it.status.takesSeat }
    val waiting: List<Booking> get() = bookings.filter { it.status == BookingStatus.WAITING }

    private val hasSeat get() = taken < session.capacity.value

    fun book(
        request: Request,
        now: Instant,
    ): Outcome<RosterRefusal, Changed> =
        if (now < session.rules.opensAt(session.startsAt)) refuse(RosterRefusal.NOT_OPEN_YET) else add(request, now)

    /** Staff put somebody on the list: the booking window does not count, and nobody is put on the waitlist. */
    fun addByStaff(
        request: Request,
        now: Instant,
    ): Outcome<RosterRefusal, Changed> = if (hasSeat) add(request, now, byStaff = true) else refuse(RosterRefusal.FULL)

    private fun add(
        request: Request,
        now: Instant,
        byStaff: Boolean = false,
    ): Outcome<RosterRefusal, Changed> {
        // Staff may add a person who walked in after the class began.
        val closed = if (byStaff) now >= session.endsAt else session.hasStarted(now)
        val seat = hasSeat && (byStaff || waiting.isEmpty())
        val refusal =
            when {
                session.status != SessionStatus.SCHEDULED -> RosterRefusal.CANCELLED
                closed -> RosterRefusal.STARTED
                bookings.any { it.person == request.person && holds(it) } -> RosterRefusal.ALREADY_BOOKED
                !seat && waiting.size >= session.rules.waitlist -> RosterRefusal.FULL
                else -> null
            }
        return if (refusal != null) {
            refuse(refusal)
        } else {
            val freeUntil = session.rules.freeUntil(session.startsAt)
            val waiting =
                Booking(request.id, session.id, request.person, BookingStatus.WAITING, request.code, now, freeUntil)
            Outcome.success(if (seat) session.seated(waiting, now) else Changed(waiting, BookingChange.WAITING))
        }
    }

    /** An answer to a booking that does not wait for one any more is refused and changes nothing. */
    fun settle(
        id: BookingId,
        answer: PaymentAnswer,
        now: Instant,
    ): Outcome<RosterRefusal, List<Changed>> =
        find(id) { it.status == BookingStatus.PAYING }.flatMap { booking ->
            Outcome.success(
                when {
                    answer == PaymentAnswer.PAID -> {
                        listOf(paid(booking, now))
                    }

                    // Nobody else in the line would fare better, so they keep their turn and billing is asked again.
                    answer == PaymentAnswer.NONE_IN_TIME && booking.movedUp && !session.hasStarted(now) -> {
                        listOf(session.seated(booking.become(BookingStatus.PAYING), now))
                    }

                    else -> {
                        // Without an answer the credits may still be taken later.
                        val release = CreditAction.RELEASE.takeIf { answer == PaymentAnswer.NONE_IN_TIME }
                        val gone = booking.become(BookingStatus.DECLINED).copy(payingSince = null)
                        withNext(Changed(gone, BookingChange.DECLINED, release), now)
                    }
                },
            )
        }

    /** Gives the seat back; the first in line gets it. */
    fun cancel(
        id: BookingId,
        now: Instant,
    ): Outcome<RosterRefusal, List<Changed>> =
        find(id) { it.status.isOpen }.flatMap { booking ->
            when {
                session.hasStarted(now) -> {
                    refuse(RosterRefusal.STARTED)
                }

                booking.status == BookingStatus.WAITING -> {
                    Outcome.success(listOf(Changed(booking.become(BookingStatus.CANCELLED), BookingChange.CANCELLED)))
                }

                else -> {
                    // Whoever has not paid yet has nothing to be sorry for.
                    val late = booking.status == BookingStatus.BOOKED && now > booking.freeUntil
                    val gone =
                        if (late) {
                            Changed(booking.become(BookingStatus.LATE_CANCELLED), BookingChange.LATE_CANCELLED)
                        } else {
                            session.cancelled(booking, BookingChange.CANCELLED)
                        }
                    Outcome.success(withNext(gone, now))
                }
            }
        }

    /** After [gone] the first in line move up, unless the class has begun. */
    private fun withNext(
        gone: Changed,
        now: Instant,
    ): List<Changed> {
        val stay = bookings.filterNot { it.id == gone.booking.id }
        val seats = if (session.hasStarted(now)) 0 else session.capacity.value - stay.count { it.status.takesSeat }
        val next =
            waiting.take(seats.coerceAtLeast(0)).map {
                val freeUntil = maxOf(it.freeUntil, now + TIME_TO_DECIDE)
                session.seated(it.become(BookingStatus.WAITING).copy(freeUntil = freeUntil, movedUp = true), now)
            }
        return listOf(gone) + next
    }

    /** The person is there. Nobody is long before the class, and a mark set by mistake would take away the way out. */
    fun attend(
        id: BookingId,
        now: Instant,
    ): Outcome<RosterRefusal, Changed> =
        when {
            session.status == SessionStatus.CANCELLED -> {
                refuse(RosterRefusal.CANCELLED)
            }

            now < session.startsAt - DOORS_OPEN -> {
                refuse(RosterRefusal.TOO_EARLY)
            }

            bookings.any { it.id == id && it.status == BookingStatus.ATTENDED } -> {
                refuse(RosterRefusal.ALREADY_THERE)
            }

            else -> {
                find(id) { it.status == BookingStatus.BOOKED || it.status == BookingStatus.MISSED }
                    .flatMap { Outcome.success(Changed(it.become(BookingStatus.ATTENDED), BookingChange.ATTENDED)) }
            }
        }

    /** Closes the class list: whoever has a seat and was not there missed the class. */
    fun complete(now: Instant): Outcome<RosterRefusal, List<Changed>> =
        when {
            session.status != SessionStatus.SCHEDULED || !session.hasStarted(now) -> {
                refuse(RosterRefusal.WRONG_STATE)
            }

            else -> {
                // Whoever moved up shortly before the class had no time to say no: that is no strike.
                val (excused, missed) =
                    bookings
                        .filter { it.status == BookingStatus.BOOKED || it.status == BookingStatus.PAYING }
                        .partition { it.status == BookingStatus.PAYING || it.freeUntil > session.startsAt }
                val left = (excused + waiting).map { session.cancelled(it, BookingChange.CANCELLED) }
                Outcome.success(missed.map { Changed(it.become(BookingStatus.MISSED), BookingChange.MISSED) } + left)
            }
        }

    /** The class does not take place; people who are there already have to hear it too. */
    fun callOff(): Outcome<RosterRefusal, List<Changed>> =
        if (session.status != SessionStatus.SCHEDULED) {
            refuse(RosterRefusal.WRONG_STATE)
        } else {
            val open = bookings.filter { it.status.isOpen || it.status == BookingStatus.ATTENDED }
            Outcome.success(open.map { session.cancelled(it, BookingChange.CLASS_CANCELLED) })
        }

    private fun find(
        id: BookingId,
        fits: (Booking) -> Boolean,
    ): Outcome<RosterRefusal, Booking> {
        val booking = bookings.find { it.id == id }
        return when {
            booking == null -> refuse(RosterRefusal.NO_SUCH_BOOKING)
            !fits(booking) -> refuse(RosterRefusal.WRONG_STATE)
            else -> Outcome.success(booking)
        }
    }

    companion object {
        /** Whoever moves up can say no for so long without a strike. */
        val TIME_TO_DECIDE: Duration = Duration.ofHours(1)

        /** People are checked in from so long before the class. */
        val DOORS_OPEN: Duration = Duration.ofHours(2)
    }
}

private fun holds(booking: Booking) = booking.status.isOpen || booking.status.takesSeat

private fun refuse(reason: RosterRefusal): Outcome<RosterRefusal, Nothing> = Outcome.failure(reason)

/** The seat is theirs at once when it costs nothing; otherwise it is kept until it is paid. */
private fun ClassSession.seated(
    booking: Booking,
    now: Instant,
): Changed =
    if (rules.credits == 0) {
        val change = if (booking.movedUp) BookingChange.PROMOTED else BookingChange.BOOKED
        Changed(booking.copy(status = BookingStatus.BOOKED), change)
    } else {
        val paying = booking.copy(status = BookingStatus.PAYING, payingSince = now)
        Changed(paying, BookingChange.PAYING, CreditAction.PAY)
    }

private fun paid(
    booking: Booking,
    now: Instant,
): Changed {
    val booked = booking.become(BookingStatus.BOOKED).copy(payingSince = null)
    return if (booking.movedUp) {
        Changed(booked.copy(freeUntil = maxOf(booking.freeUntil, now + Roster.TIME_TO_DECIDE)), BookingChange.PROMOTED)
    } else {
        Changed(booked, BookingChange.BOOKED)
    }
}

/** What they paid comes back. */
private fun ClassSession.cancelled(
    booking: Booking,
    change: BookingChange,
): Changed {
    val paid = rules.credits > 0 && booking.status.takesSeat
    val gone = booking.become(BookingStatus.CANCELLED).copy(payingSince = null)
    return Changed(gone, change, CreditAction.RELEASE.takeIf { paid })
}
