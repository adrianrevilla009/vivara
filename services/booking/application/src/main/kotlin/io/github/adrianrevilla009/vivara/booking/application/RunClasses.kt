package io.github.adrianrevilla009.vivara.booking.application

import io.github.adrianrevilla009.vivara.booking.domain.Booking
import io.github.adrianrevilla009.vivara.booking.domain.BookingId
import io.github.adrianrevilla009.vivara.booking.domain.Changed
import io.github.adrianrevilla009.vivara.booking.domain.CheckInCode
import io.github.adrianrevilla009.vivara.booking.domain.ClassSession
import io.github.adrianrevilla009.vivara.booking.domain.Request
import io.github.adrianrevilla009.vivara.booking.domain.Roster
import io.github.adrianrevilla009.vivara.booking.domain.RosterRefusal
import io.github.adrianrevilla009.vivara.booking.domain.SessionId
import io.github.adrianrevilla009.vivara.platform.idempotency.Fingerprint
import io.github.adrianrevilla009.vivara.platform.idempotency.IdempotencyKey
import io.github.adrianrevilla009.vivara.platform.kernel.Outcome
import io.github.adrianrevilla009.vivara.platform.kernel.context.RequestContext
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.UuidV7
import io.github.adrianrevilla009.vivara.platform.kernel.map
import io.github.adrianrevilla009.vivara.platform.kernel.time.TimeSource

data class ClassList(
    val session: ClassSession,
    val bookings: List<Booking>,
)

/** What staff do at the door. */
@Suppress("LongParameterList") // the ports of the use case
class RunClasses(
    private val work: Work,
    private val log: CommandLog,
    private val lists: ClassLists,
    private val bookings: Bookings,
    private val members: Members,
    private val timetable: Timetable,
    private val trail: Trail,
    private val codes: Codes,
    private val time: TimeSource,
) {
    private val ids = UuidV7(time)

    fun list(
        context: RequestContext,
        id: SessionId,
    ): Outcome<Refusal, ClassList> =
        context.ifMay(BOOKINGS_MANAGE) {
            work.run(context.tenantId) {
                val session = timetable.find(id, context.person)?.session
                session?.let { Outcome.success(ClassList(it, bookings.of(id))) } ?: refused(Refusal.NOT_FOUND)
            }
        }

    /** Adds somebody whatever the booking window says; the seats of the class still hold. */
    fun add(
        context: RequestContext,
        key: IdempotencyKey,
        session: SessionId,
        person: ActorId,
    ): Outcome<Refusal, BookingId> =
        context
            .ifMay(BOOKINGS_MANAGE) {
                work.run(context.tenantId) {
                    log.once(
                        context.tenantId,
                        key,
                        Fingerprint.of(context.actor, "add-person", "$session", "$person"),
                    ) {
                        bookings.lockPerson(context.tenantId, person)
                        if (members.hasLeft(person)) {
                            refused(Refusal.NOT_A_MEMBER)
                        } else {
                            val request = Request(BookingId(ids.next()), person, codes.next())
                            lists
                                .change(context.tenantId, session) { it.addByStaff(request, time.now()).map(::listOf) }
                                .map { "${request.id}" }
                                .recorded(context, "booking.added", session, mapOf("personId" to "$person"))
                        }
                    }
                }
            }.map(BookingId::parse)

    /** Takes somebody off the list, with the same consequences as when they cancel. */
    fun remove(
        context: RequestContext,
        id: BookingId,
    ): Outcome<Refusal, Unit> =
        onBooking(context, { bookings.find(id) }, "booking.removed") { roster, booking ->
            roster.cancel(booking.id, time.now())
        }.map { }

    fun attend(
        context: RequestContext,
        id: BookingId,
    ): Outcome<Refusal, Unit> =
        onBooking(context, { bookings.find(id) }, "booking.attended") { roster, booking ->
            roster.attend(booking.id, time.now()).map(::listOf)
        }.map { }

    /** The person says their code. Returns the booking, which was not checked in before. */
    fun checkIn(
        context: RequestContext,
        code: CheckInCode,
    ): Outcome<Refusal, Booking> =
        onBooking(context, { bookings.find(code) }) { roster, booking ->
            val now = time.now()
            if (now >= roster.session.endsAt) {
                Outcome.failure(RosterRefusal.STARTED)
            } else {
                roster.attend(booking.id, now).map(::listOf)
            }
        }

    private fun onBooking(
        context: RequestContext,
        find: () -> Booking?,
        action: String? = null,
        change: (
            Roster,
            Booking,
        ) -> Outcome<RosterRefusal, List<Changed>>,
    ): Outcome<Refusal, Booking> =
        context.ifMay(BOOKINGS_MANAGE) {
            work.run(context.tenantId) {
                val booking = find()
                if (booking == null) {
                    refused(Refusal.NOT_FOUND)
                } else {
                    lists
                        .change(context.tenantId, booking.session) { change(it, booking) }
                        .map { it.first().booking }
                        .recorded(context, action, booking.session, mapOf("personId" to "${booking.person}"))
                }
            }
        }

    /** Everybody with a seat who was not checked in missed the class. */
    fun complete(
        context: RequestContext,
        id: SessionId,
    ): Outcome<Refusal, Unit> =
        context.ifMay(BOOKINGS_MANAGE) {
            work.run(context.tenantId) {
                lists.complete(context.tenantId, id).map { }.recorded(context, "class.completed", id)
            }
        }

    fun callOff(
        context: RequestContext,
        id: SessionId,
    ): Outcome<Refusal, Unit> =
        context.ifMay(CLASSES_MANAGE) {
            work.run(context.tenantId) {
                lists.callOff(context.tenantId, id).map { }.recorded(context, "class.cancelled", id)
            }
        }

    private fun <T> Outcome<Refusal, T>.recorded(
        context: RequestContext,
        action: String?,
        session: SessionId,
        details: Map<String, String> = emptyMap(),
    ) = map {
        action?.let { trail.record(context.tenantId, context.actor, it, "class" to "$session", details) }
        it
    }
}
