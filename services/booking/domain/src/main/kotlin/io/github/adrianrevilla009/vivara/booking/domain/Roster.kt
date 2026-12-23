package io.github.adrianrevilla009.vivara.booking.domain

import io.github.adrianrevilla009.vivara.platform.kernel.Outcome
import io.github.adrianrevilla009.vivara.platform.kernel.flatMap
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import java.time.Duration
import java.time.Instant

enum class BookingStatus {
    BOOKED,
    WAITING,
    CANCELLED,

    /** Too late to be free: a strike. */
    LATE_CANCELLED,
    ATTENDED,

    /** Did not come: a strike. */
    MISSED,
    ;

    val takesSeat get() = this == BOOKED || this == ATTENDED || this == MISSED
    val isOpen get() = this == BOOKED || this == WAITING
}

/** What happened to a booking; its status alone does not say why. */
enum class BookingChange { BOOKED, WAITING, PROMOTED, CANCELLED, LATE_CANCELLED, CLASS_CANCELLED, ATTENDED, MISSED }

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
            val status = if (seat) BookingStatus.BOOKED else BookingStatus.WAITING
            val freeUntil = session.rules.freeUntil(session.startsAt)
            val booking = Booking(request.id, session.id, request.person, status, request.code, now, freeUntil)
            Outcome.success(Changed(booking, if (seat) BookingChange.BOOKED else BookingChange.WAITING))
        }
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
                    val late = now > booking.freeUntil
                    val gone =
                        if (late) {
                            Changed(booking.become(BookingStatus.LATE_CANCELLED), BookingChange.LATE_CANCELLED)
                        } else {
                            Changed(booking.become(BookingStatus.CANCELLED), BookingChange.CANCELLED)
                        }
                    Outcome.success(listOf(gone) + after(gone).promote(now))
                }
            }
        }

    private fun after(change: Changed) =
        Roster(session, bookings.map { if (it.id == change.booking.id) change.booking else it })

    private fun promote(now: Instant): List<Changed> {
        val seats = (session.capacity.value - taken).coerceAtLeast(0)
        return waiting.take(seats).map {
            val freeUntil = maxOf(it.freeUntil, now + TIME_TO_DECIDE)
            Changed(it.become(BookingStatus.BOOKED).copy(freeUntil = freeUntil), BookingChange.PROMOTED)
        }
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
                        .filter { it.status == BookingStatus.BOOKED }
                        .partition { it.freeUntil > session.startsAt }
                val left =
                    (excused + waiting).map { Changed(it.become(BookingStatus.CANCELLED), BookingChange.CANCELLED) }
                Outcome.success(missed.map { Changed(it.become(BookingStatus.MISSED), BookingChange.MISSED) } + left)
            }
        }

    /** The class does not take place; people who are there already have to hear it too. */
    fun callOff(): Outcome<RosterRefusal, List<Changed>> =
        if (session.status != SessionStatus.SCHEDULED) {
            refuse(RosterRefusal.WRONG_STATE)
        } else {
            val open = bookings.filter { it.status.isOpen || it.status == BookingStatus.ATTENDED }
            Outcome.success(open.map { Changed(it.become(BookingStatus.CANCELLED), BookingChange.CLASS_CANCELLED) })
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
