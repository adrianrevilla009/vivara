package io.github.adrianrevilla009.vivara.videosessions.application

import io.github.adrianrevilla009.vivara.platform.idempotency.Fingerprint
import io.github.adrianrevilla009.vivara.platform.idempotency.IdempotencyKey
import io.github.adrianrevilla009.vivara.platform.kernel.Outcome
import io.github.adrianrevilla009.vivara.platform.kernel.context.Actor
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.videosessions.domain.Appointment
import io.github.adrianrevilla009.vivara.videosessions.domain.AppointmentId
import io.github.adrianrevilla009.vivara.videosessions.domain.Busy
import io.github.adrianrevilla009.vivara.videosessions.domain.Change
import io.github.adrianrevilla009.vivara.videosessions.domain.FreeText
import io.github.adrianrevilla009.vivara.videosessions.domain.Offer
import io.github.adrianrevilla009.vivara.videosessions.domain.Person
import java.time.Duration
import java.time.Instant

/** Runs work in one transaction. Never call the video server inside. */
interface Work {
    /** Sees the tenant, and of health data what [person] may see. */
    fun <T : Any> run(
        tenant: TenantId,
        person: ActorId,
        work: () -> T,
    ): T

    /** Sees the tenant without any health data. */
    fun <T : Any> run(
        tenant: TenantId,
        work: () -> T,
    ): T

    /** Sees what belongs to [person] whatever the tenant. */
    fun <T : Any> asPerson(
        person: ActorId,
        work: () -> T,
    ): T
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

interface Offers {
    fun all(): List<Offer>

    fun of(professional: ActorId): Offer?

    fun save(offer: Offer)

    fun remove(professional: ActorId)
}

interface Appointments {
    fun find(id: AppointmentId): Appointment?

    /** Makes other changes of it wait until the transaction ends. */
    fun lock(id: AppointmentId): Appointment?

    /** In the order of their start. */
    fun of(
        person: ActorId,
        since: Instant,
    ): List<Appointment>

    /** Booked, and not begun at [now]. */
    fun coming(
        person: ActorId,
        now: Instant,
    ): List<Appointment>

    /** How many this client got since then, with those that were cancelled. */
    fun countMade(
        client: ActorId,
        since: Instant,
    ): Int

    /** Neither ended nor cancelled, though they may have begun. */
    fun unfinished(person: ActorId): List<Appointment>

    /** When any of [people] has an appointment that is not cancelled and ends after [now]. */
    fun busy(
        people: Collection<ActorId>,
        now: Instant,
    ): List<Busy>

    /** Changes nothing and says false when one of the two has another appointment then. */
    fun add(
        appointment: Appointment,
        now: Instant,
    ): Boolean

    fun save(appointment: Appointment)
}

/** Finds work of all tenants for the scheduler, in its own transaction; every change happens in the [Work] of one. */
interface Rounds {
    /** Open ones whose end was before [end]. */
    fun overdue(end: Instant): List<Pair<TenantId, AppointmentId>>

    /** Rooms that may still exist though their session is over. */
    fun leftRooms(): List<Pair<TenantId, AppointmentId>>
}

/** Remembers which rooms exist on the video server, so that every one is closed in the end. */
interface RoomBook {
    fun opened(id: AppointmentId)

    fun closed(id: AppointmentId)

    /** False when somebody has opened the room again or is closing it. */
    fun claim(id: AppointmentId): Boolean
}

/** Health data of an appointment. The stores show each part only to who may read it. */
interface Notes {
    fun answers(id: AppointmentId): List<FreeText>

    fun answer(
        appointment: Appointment,
        answers: List<FreeText>,
    )

    fun note(id: AppointmentId): FreeText?

    fun write(
        appointment: Appointment,
        note: FreeText,
    )

    fun summary(id: AppointmentId): Summary?

    /** Once it is shared, it stays so. */
    fun write(
        appointment: Appointment,
        summary: Summary,
    )
}

data class Summary(
    val text: FreeText,
    val shared: Boolean,
)

/** Whether people agreed that we keep data about their health. */
interface Consents {
    /** The version of the text [person] agreed to. The answer holds until the transaction ends. */
    fun agreedTo(person: ActorId): Int?

    /** Takes null for a no; changes nothing when something newer is known. */
    fun record(
        person: ActorId,
        version: Int?,
        at: Instant,
    )
}

/**
 * What the tenant service said about who is here. A token outlives a membership by some
 * minutes, so its word is not enough.
 */
interface Members {
    /** Makes other requests of these people wait until the transaction ends. */
    fun lock(
        tenant: TenantId,
        people: Collection<ActorId>,
    )

    /**
     * Keeps the newest word about a person: whether they are in the tenant and whether their role allows
     * appointments with clients. False when a newer one is known already.
     */
    fun note(
        person: ActorId,
        here: Boolean,
        offering: Boolean,
        at: Instant,
    ): Boolean

    /** False for people nobody told us about: news from before this service began may be gone. */
    fun hasLeft(person: ActorId): Boolean

    /** Whether somebody left, or lost the role that allows appointments with clients. */
    fun offersNoMore(person: ActorId): Boolean
}

/** Lets one person into one room. */
data class Ticket(
    val url: String,
    val token: String,
) {
    override fun toString() = "Ticket($url)"
}

class RoomsAway(
    cause: Throwable? = null,
) : RuntimeException("The video server does not answer", cause)

/** The video server. */
interface Rooms {
    /** Without a room nobody gets in, whatever their ticket says. Repeating it changes nothing. Throws [RoomsAway]. */
    fun open(
        id: AppointmentId,
        emptyFor: Duration,
    )

    /** Whoever is in is sent out. A room that is gone already is fine. Throws [RoomsAway]. */
    fun close(id: AppointmentId)

    /** Asks nobody. */
    fun ticket(
        id: AppointmentId,
        person: Person,
        now: Instant,
    ): Ticket
}

fun interface AppointmentEvents {
    fun changed(
        tenant: TenantId,
        appointment: Appointment,
        change: Change,
        by: ActorId?,
        at: Instant,
    )
}

/** Writes who read health data of somebody else; call it inside [Work]. */
fun interface AccessLog {
    fun read(
        tenant: TenantId,
        actor: Actor,
        what: String,
        appointment: AppointmentId,
        client: ActorId,
    )
}
