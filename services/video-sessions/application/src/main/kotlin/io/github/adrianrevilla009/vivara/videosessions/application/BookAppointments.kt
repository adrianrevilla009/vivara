package io.github.adrianrevilla009.vivara.videosessions.application

import io.github.adrianrevilla009.vivara.platform.idempotency.Fingerprint
import io.github.adrianrevilla009.vivara.platform.idempotency.IdempotencyKey
import io.github.adrianrevilla009.vivara.platform.kernel.Outcome
import io.github.adrianrevilla009.vivara.platform.kernel.context.RequestContext
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.kernel.id.UuidV7
import io.github.adrianrevilla009.vivara.platform.kernel.map
import io.github.adrianrevilla009.vivara.platform.kernel.time.TimeSource
import io.github.adrianrevilla009.vivara.videosessions.domain.Appointment
import io.github.adrianrevilla009.vivara.videosessions.domain.AppointmentId
import io.github.adrianrevilla009.vivara.videosessions.domain.Change
import io.github.adrianrevilla009.vivara.videosessions.domain.Offer
import io.github.adrianrevilla009.vivara.videosessions.domain.Person
import java.time.Duration
import java.time.Instant

/** Clients and professionals make appointments, look at them and cancel them. */
@Suppress("LongParameterList") // the ports of the use case
class BookAppointments(
    private val work: Work,
    private val log: CommandLog,
    private val offers: Offers,
    private val appointments: Appointments,
    private val members: Members,
    private val events: AppointmentEvents,
    private val time: TimeSource,
) {
    private val ids = UuidV7(time)

    fun mine(context: RequestContext): List<Appointment> =
        work.run(context.tenantId) { appointments.of(context.person, time.now() - HISTORY) }

    fun find(
        context: RequestContext,
        id: AppointmentId,
    ): Outcome<Refusal, Appointment> =
        work.run(context.tenantId) {
            appointments.find(id)?.takeIf { it.concerns(context.person) }?.let { Outcome.success(it) }
                ?: refused(Refusal.NOT_FOUND)
        }

    /** A client takes a free slot. */
    fun book(
        context: RequestContext,
        key: IdempotencyKey,
        client: Person,
        professional: ActorId,
        startsAt: Instant,
    ): Outcome<Refusal, AppointmentId> =
        once(context, key, setOf(client.id, professional), "book", "$professional", "$startsAt") { now ->
            val offer = offers.of(professional)?.takeUnless { members.offersNoMore(professional) }
            val busy = appointments.busy(setOf(client.id, professional), now)
            when {
                members.hasLeft(client.id) -> refused(Refusal.NOT_ALLOWED)
                offer == null || professional == client.id -> refused(Refusal.NOT_FOUND)
                appointments.coming(client.id, now).size >= MOST_COMING -> refused(Refusal.TOO_MANY)
                appointments.countMade(client.id, now - DAY) >= MOST_A_DAY -> refused(Refusal.TOO_MANY)
                startsAt !in offer.slots(busy, now) -> refused(Refusal.SLOT_TAKEN)
                else -> add(context, offer, client, startsAt)
            }
        }

    /** A professional makes an appointment for a client, at any time that both have free. */
    fun bookFor(
        context: RequestContext,
        key: IdempotencyKey,
        client: Person,
        startsAt: Instant,
    ): Outcome<Refusal, AppointmentId> =
        context.ifMay(APPOINTMENTS_MANAGE) {
            val me = context.person
            once(context, key, setOf(client.id, me), "book-for", "${client.id}", "$startsAt") { now ->
                val offer = offers.of(me)
                when {
                    members.offersNoMore(me) -> refused(Refusal.NOT_ALLOWED)
                    client.id == me || members.hasLeft(client.id) -> refused(Refusal.NOT_A_MEMBER)
                    offer == null -> refused(Refusal.NOT_FOUND)
                    startsAt !in now..(now + Offer.AHEAD) -> refused(Refusal.WRONG_TIME)
                    else -> add(context, offer, client, startsAt)
                }
            }
        }

    private fun once(
        context: RequestContext,
        key: IdempotencyKey,
        people: Set<ActorId>,
        vararg what: String,
        command: (Instant) -> Outcome<Refusal, String>,
    ): Outcome<Refusal, AppointmentId> =
        work
            .run(context.tenantId) {
                log.once(context.tenantId, key, Fingerprint.of(context.actor, *what)) {
                    members.lock(context.tenantId, people)
                    command(time.now())
                }
            }.map(AppointmentId::parse)

    private fun add(
        context: RequestContext,
        offer: Offer,
        client: Person,
        startsAt: Instant,
    ): Outcome<Refusal, String> {
        val new = offer.appointment(AppointmentId(ids.next()), client, startsAt)
        if (!appointments.add(new, time.now())) return refused(Refusal.SLOT_TAKEN)
        events.changed(context.tenantId, new, Change.BOOKED, context.person, time.now())
        return Outcome.success("${new.id}")
    }

    fun cancel(
        context: RequestContext,
        id: AppointmentId,
    ): Outcome<Refusal, Unit> =
        work.run(context.tenantId) {
            appointments.lock(id)?.takeIf { it.concerns(context.person) }?.let {
                cancel(context.tenantId, it, context.person)
            } ?: refused(Refusal.NOT_FOUND)
        }

    private fun cancel(
        tenant: TenantId,
        appointment: Appointment,
        by: ActorId?,
    ): Outcome<Refusal, Unit> =
        appointment.cancel(time.now()).asRefusal().map {
            if (it != appointment) {
                appointments.save(it)
                events.changed(tenant, it, Change.CANCELLED, by, time.now())
            }
        }

    /**
     * Somebody came to the tenant or left it; then their appointments are off. [offering] says whether their
     * role still allows appointments with clients. Older news than what is known changes nothing.
     */
    fun follow(
        tenant: TenantId,
        person: ActorId,
        here: Boolean,
        offering: Boolean,
        at: Instant,
    ) {
        work.run(tenant) {
            members.lock(tenant, setOf(person))
            if (members.note(person, here, offering, at)) {
                if (!here || !offering) offers.remove(person)
                callOff(tenant, person) { !here || (!offering && it.professional.id == person) }
            }
        }
    }

    /** The schedule closes the rooms of those that are going on. */
    private fun callOff(
        tenant: TenantId,
        person: ActorId,
        which: (Appointment) -> Boolean,
    ) = appointments
        .unfinished(person)
        .filter(which)
        // In one order, so that two of these never wait for each other for ever.
        .sortedBy { it.id.value }
        .mapNotNull { appointments.lock(it.id) }
        .forEach { known ->
            cancel(tenant, known, by = null)
            known.end().map {
                if (it != known) {
                    appointments.save(it)
                    events.changed(tenant, it, Change.ENDED, by = null, time.now())
                }
            }
        }

    companion object {
        val HISTORY: Duration = Duration.ofDays(90)
        const val MOST_COMING = 10

        /** Each one, and each cancellation, writes to the professional. */
        const val MOST_A_DAY = 20
        private val DAY: Duration = Duration.ofDays(1)
    }
}
