package io.github.adrianrevilla009.vivara.booking.application

import io.github.adrianrevilla009.vivara.booking.domain.Booking
import io.github.adrianrevilla009.vivara.booking.domain.BookingId
import io.github.adrianrevilla009.vivara.booking.domain.Policy
import io.github.adrianrevilla009.vivara.booking.domain.Request
import io.github.adrianrevilla009.vivara.booking.domain.SessionId
import io.github.adrianrevilla009.vivara.platform.idempotency.Fingerprint
import io.github.adrianrevilla009.vivara.platform.idempotency.IdempotencyKey
import io.github.adrianrevilla009.vivara.platform.kernel.Outcome
import io.github.adrianrevilla009.vivara.platform.kernel.context.RequestContext
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.kernel.id.UuidV7
import io.github.adrianrevilla009.vivara.platform.kernel.map
import io.github.adrianrevilla009.vivara.platform.kernel.time.TimeSource
import java.time.Duration
import java.time.Instant

/** What people do for themselves: look, book and cancel. */
@Suppress("LongParameterList") // the ports of the use case
class BookClasses(
    private val work: Work,
    private val log: CommandLog,
    private val lists: ClassLists,
    private val bookings: Bookings,
    private val policies: Policies,
    private val members: Members,
    private val timetable: Timetable,
    private val codes: Codes,
    private val time: TimeSource,
) {
    private val ids = UuidV7(time)

    /** Classes that begin from [from] to [to]; the caller keeps the period short. */
    fun timetable(
        context: RequestContext,
        from: Instant,
        to: Instant,
    ): List<TimetableEntry> = work.run(context.tenantId) { timetable.between(from, to, context.person) }

    fun session(
        context: RequestContext,
        id: SessionId,
    ): Outcome<Refusal, TimetableEntry> =
        work.run(context.tenantId) {
            timetable.find(id, context.person)?.let { Outcome.success(it) } ?: refused(Refusal.NOT_FOUND)
        }

    /** The person's own classes, those of the last [HISTORY] included. */
    fun mine(context: RequestContext): List<TimetableEntry> =
        work.run(context.tenantId) { timetable.of(context.person, time.now() - HISTORY) }

    /** Takes a seat, or a place in the waitlist when there is none. */
    fun book(
        context: RequestContext,
        key: IdempotencyKey,
        session: SessionId,
    ): Outcome<Refusal, BookingId> =
        work
            .run(context.tenantId) {
                log.once(context.tenantId, key, Fingerprint.of(context.actor, "book", "$session")) {
                    bookings.lockPerson(context.tenantId, context.person)
                    val now = time.now()
                    obstacle(context.person, now)?.let(::refused) ?: take(context, session, now).map { "${it.id}" }
                }
            }.map(BookingId::parse)

    private fun take(
        context: RequestContext,
        session: SessionId,
        now: Instant,
    ): Outcome<Refusal, Booking> =
        lists
            .change(context.tenantId, session) { roster ->
                roster.book(Request(BookingId(ids.next()), context.person, codes.next()), now).map(::listOf)
            }.map { it.single().booking }

    private fun obstacle(
        person: ActorId,
        now: Instant,
    ): Refusal? {
        val policy = policies.current()
        return when {
            members.hasLeft(person) -> Refusal.NOT_ALLOWED
            policy.isBarred(bookings.strikes(person, now - Policy.STRIKES_COUNT_FOR)) -> Refusal.BARRED
            bookings.upcoming(person, now).size >= policy.mostUpcoming -> Refusal.TOO_MANY_BOOKINGS
            else -> null
        }
    }

    fun cancel(
        context: RequestContext,
        id: BookingId,
    ): Outcome<Refusal, Unit> =
        work.run(context.tenantId) {
            val booking = bookings.find(id)?.takeIf { it.person == context.person }
            if (booking == null) {
                refused(Refusal.NOT_FOUND)
            } else {
                lists.change(context.tenantId, booking.session) { it.cancel(id, time.now()) }.map { }
            }
        }

    /**
     * Somebody came to the tenant or left it; then their seats go to others. Older news than
     * what is known changes nothing: the person may have come back since.
     */
    fun follow(
        tenant: TenantId,
        person: ActorId,
        here: Boolean,
        at: Instant,
    ) {
        work.run(tenant) {
            bookings.lockPerson(tenant, person)
            if (members.note(person, here, at) && !here) {
                // In one order, so that two who leave at once never wait for each other.
                bookings.upcoming(person, time.now()).sortedBy { it.session.value }.forEach { booking ->
                    lists.change(tenant, booking.session) { it.cancel(booking.id, time.now()) }
                }
            }
        }
    }

    companion object {
        val HISTORY: Duration = Duration.ofDays(90)
    }
}
