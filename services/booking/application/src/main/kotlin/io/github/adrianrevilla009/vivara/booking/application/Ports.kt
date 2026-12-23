package io.github.adrianrevilla009.vivara.booking.application

import io.github.adrianrevilla009.vivara.booking.domain.Booking
import io.github.adrianrevilla009.vivara.booking.domain.BookingId
import io.github.adrianrevilla009.vivara.booking.domain.Changed
import io.github.adrianrevilla009.vivara.booking.domain.CheckInCode
import io.github.adrianrevilla009.vivara.booking.domain.ClassSession
import io.github.adrianrevilla009.vivara.booking.domain.ClassType
import io.github.adrianrevilla009.vivara.booking.domain.ClassTypeId
import io.github.adrianrevilla009.vivara.booking.domain.CreditAction
import io.github.adrianrevilla009.vivara.booking.domain.Location
import io.github.adrianrevilla009.vivara.booking.domain.LocationId
import io.github.adrianrevilla009.vivara.booking.domain.Policy
import io.github.adrianrevilla009.vivara.booking.domain.Room
import io.github.adrianrevilla009.vivara.booking.domain.RoomId
import io.github.adrianrevilla009.vivara.booking.domain.SessionId
import io.github.adrianrevilla009.vivara.booking.domain.SessionStatus
import io.github.adrianrevilla009.vivara.booking.domain.WeeklyClass
import io.github.adrianrevilla009.vivara.booking.domain.WeeklyClassId
import io.github.adrianrevilla009.vivara.platform.idempotency.Fingerprint
import io.github.adrianrevilla009.vivara.platform.idempotency.IdempotencyKey
import io.github.adrianrevilla009.vivara.platform.kernel.Outcome
import io.github.adrianrevilla009.vivara.platform.kernel.context.Actor
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import java.time.Instant
import java.time.LocalDate

/** Runs work in one transaction that sees one tenant. */
interface Work {
    fun <T : Any> run(
        tenant: TenantId,
        work: () -> T,
    ): T

    /** Tenants that have weekly classes; for the scheduler. */
    fun tenantsWithWeeklyClasses(): List<TenantId>

    /** Bookings that wait for their payment since before [before]; for the scheduler. */
    fun unpaidSince(before: Instant): List<Pair<TenantId, BookingId>>
}

/** Runs a command once per key, unless it refuses; call it inside [Work]. */
fun interface CommandLog {
    fun once(
        tenant: TenantId,
        key: IdempotencyKey,
        fingerprint: Fingerprint,
        command: () -> Outcome<Refusal, String>,
    ): Outcome<Refusal, String>
}

interface Places {
    /** Makes others who plan classes of the tenant wait until the transaction ends. */
    fun lockPlanning(tenant: TenantId)

    fun locations(): List<Location>

    fun rooms(): List<Room>

    fun add(location: Location)

    fun add(room: Room)

    /** Days of today and later on which a location is closed. */
    fun closedDays(location: LocationId): Set<LocalDate>

    fun close(
        location: LocationId,
        date: LocalDate,
    )

    fun reopen(
        location: LocationId,
        date: LocalDate,
    )
}

interface ClassTypes {
    fun all(): List<ClassType>

    fun find(id: ClassTypeId): ClassType?

    fun add(type: ClassType)
}

interface WeeklyClasses {
    fun all(): List<WeeklyClass>

    fun find(id: WeeklyClassId): WeeklyClass?

    fun add(weekly: WeeklyClass)

    fun remove(id: WeeklyClassId)
}

interface Policies {
    fun current(): Policy

    fun set(policy: Policy)
}

interface Sessions {
    /** Changes nothing and says false when the room or the instructor is taken, or the weekly class has it already. */
    fun add(session: ClassSession): Boolean

    /** Whether its room or instructor has another class at that time. */
    fun clashes(session: ClassSession): Boolean

    /** Makes other changes of the session wait until the transaction ends. */
    fun lock(id: SessionId): ClassSession?

    fun save(
        id: SessionId,
        status: SessionStatus,
    )

    /** Scheduled and not begun at [now], in the order of their start. */
    fun comingOf(
        weekly: WeeklyClassId,
        now: Instant,
    ): List<ClassSession>

    fun comingAt(
        location: LocationId,
        now: Instant,
    ): List<ClassSession>
}

interface Bookings {
    /** Makes other requests of the person wait until the transaction ends. Take it before the lock of a session. */
    fun lockPerson(
        tenant: TenantId,
        person: ActorId,
    )

    /** In the order they were made. */
    fun of(session: SessionId): List<Booking>

    fun find(id: BookingId): Booking?

    fun find(code: CheckInCode): Booking?

    /** Open bookings of classes that have not begun. */
    fun upcoming(
        person: ActorId,
        now: Instant,
    ): List<Booking>

    /** Late cancellations and missed classes since [since]. */
    fun strikes(
        person: ActorId,
        since: Instant,
    ): Int

    fun save(booking: Booking)
}

/** A class as somebody sees it in the timetable. */
data class TimetableEntry(
    val session: ClassSession,
    val taken: Int,
    val waiting: Int,
    /** The newest booking of who looks, whatever its state. */
    val mine: Booking?,
)

interface Timetable {
    /** Classes that begin in the period, in that order. */
    fun between(
        from: Instant,
        to: Instant,
        person: ActorId,
    ): List<TimetableEntry>

    fun find(
        id: SessionId,
        person: ActorId,
    ): TimetableEntry?

    /** Classes [person] has booked, waits for or went to, from [from] on. */
    fun of(
        person: ActorId,
        from: Instant,
    ): List<TimetableEntry>
}

fun interface BookingEvents {
    fun changed(
        tenant: TenantId,
        session: ClassSession,
        changed: Changed,
        at: Instant,
    )
}

/** Asks billing for the credits of a booking, or says that they are needed no more. */
fun interface Till {
    fun ask(
        tenant: TenantId,
        booking: Booking,
        action: CreditAction,
        credits: Int,
        at: Instant,
    )
}

/** Writes what staff did; call it inside [Work]. */
fun interface Trail {
    fun record(
        tenant: TenantId,
        actor: Actor,
        action: String,
        target: Pair<String, String>,
        details: Map<String, String>,
    )
}

fun interface Codes {
    /** Hard to guess. */
    fun next(): CheckInCode
}

/** Finds a room with its location. */
internal fun Places.site(room: RoomId): Pair<Location, Room>? =
    rooms().find { it.id == room }?.let { found -> locations().first { it.id == found.location } to found }

/**
 * What the tenant service said about who is here. A token outlives a membership by some
 * minutes, so its word is not enough.
 */
interface Members {
    /** Keeps the newest word about a person; false when a newer one is known already. */
    fun note(
        person: ActorId,
        here: Boolean,
        at: Instant,
    ): Boolean

    fun hasLeft(person: ActorId): Boolean
}
