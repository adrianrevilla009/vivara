package io.github.adrianrevilla009.vivara.videosessions.application

import io.github.adrianrevilla009.vivara.platform.kernel.Outcome
import io.github.adrianrevilla009.vivara.platform.kernel.context.RequestContext
import io.github.adrianrevilla009.vivara.platform.kernel.flatMap
import io.github.adrianrevilla009.vivara.platform.kernel.getOrNull
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.kernel.map
import io.github.adrianrevilla009.vivara.platform.kernel.time.TimeSource
import io.github.adrianrevilla009.vivara.videosessions.domain.Appointment
import io.github.adrianrevilla009.vivara.videosessions.domain.AppointmentId
import io.github.adrianrevilla009.vivara.videosessions.domain.Change
import java.time.Duration

/** Answers with a ticket, or with none for whoever still has to wait. */
data class Entry(
    val ticket: Ticket?,
)

/**
 * Leads from an appointment into its room and out again. A room exists only while the session is open, so a
 * ticket that is still valid opens nothing before or after.
 */
@Suppress("LongParameterList") // the ports of the use case
class HoldSessions(
    private val work: Work,
    private val appointments: Appointments,
    private val rooms: Rooms,
    private val book: RoomBook,
    private val rounds: Rounds,
    private val members: Members,
    private val events: AppointmentEvents,
    private val time: TimeSource,
) {
    /** The professional lets the client in. The room comes first: without one nobody is told to join. */
    fun open(
        context: RequestContext,
        id: AppointmentId,
    ): Outcome<Refusal, Unit> {
        val planned =
            work.run(context.tenantId) {
                held(context, appointments.lock(id)).flatMap { it.open(time.now()).asRefusal() }.map {
                    // Noted first, so that the room is found and closed whatever happens next.
                    book.opened(id)
                    it
                }
            }
        return planned.flatMap { appointment ->
            try {
                rooms.open(id, Duration.between(time.now(), appointment.closesAt))
                change(context, id, Change.STARTED) { it.open(time.now()).asRefusal() }.also {
                    if (it is Outcome.Failure) closeAgain(context.tenantId, id)
                }
            } catch (_: RoomsAway) {
                refused(Refusal.ROOMS_AWAY)
            }
        }
    }

    /** Somebody ended it while we opened the room, and knows nothing of this one. */
    private fun closeAgain(
        tenant: TenantId,
        id: AppointmentId,
    ) {
        work.run(tenant) { book.opened(id) }
        close(tenant, id)
    }

    fun end(
        context: RequestContext,
        id: AppointmentId,
    ): Outcome<Refusal, Unit> =
        change(context, id, Change.ENDED) { it.end().asRefusal() }.map { close(context.tenantId, id) }

    private fun change(
        context: RequestContext,
        id: AppointmentId,
        what: Change,
        step: (Appointment) -> Outcome<Refusal, Appointment>,
    ): Outcome<Refusal, Unit> =
        work.run(context.tenantId) {
            held(context, appointments.lock(id)).flatMap { known ->
                step(known).map { if (it != known) keep(context.tenantId, it, what, context.person) }
            }
        }

    private fun keep(
        tenant: TenantId,
        appointment: Appointment,
        what: Change,
        by: ActorId?,
    ) {
        appointments.save(appointment)
        events.changed(tenant, appointment, what, by, time.now())
    }

    /** For the client the appointment exists, but holding it is not theirs. */
    private fun held(
        context: RequestContext,
        appointment: Appointment?,
    ): Outcome<Refusal, Appointment> =
        when {
            appointment?.concerns(context.person) != true -> refused(Refusal.NOT_FOUND)
            appointment.client.id == context.person -> refused(Refusal.NOT_ALLOWED)
            members.refuse(context, appointment) -> refused(Refusal.NOT_ALLOWED)
            else -> Outcome.success(appointment)
        }

    fun enter(
        context: RequestContext,
        id: AppointmentId,
    ): Outcome<Refusal, Entry> =
        work.run(context.tenantId) {
            val now = time.now()
            val appointment = appointments.find(id)?.takeIf { it.concerns(context.person) }
            if (appointment == null) {
                refused(Refusal.NOT_FOUND)
            } else if (members.refuse(context, appointment)) {
                refused(Refusal.NOT_ALLOWED)
            } else {
                val me = listOf(appointment.professional, appointment.client).first { it.id == context.person }
                appointment.admits(now).asRefusal().map { Entry(if (it) rooms.ticket(id, me, now) else null) }
            }
        }

    /** Closes sessions that nobody ended, and rooms that could not be closed before. */
    fun tidy() {
        rounds.overdue(time.now() - Appointment.OVERTIME).forEach { (tenant, id) ->
            work.run(tenant) { finish(tenant, id) }
        }
        rounds.leftRooms().forEach { (tenant, id) ->
            // The list may be old by now, when the video server was slow.
            if (work.run(tenant) { book.claim(id) }) close(tenant, id)
        }
    }

    private fun finish(
        tenant: TenantId,
        id: AppointmentId,
    ) {
        val known = appointments.lock(id)
        val ended = known?.end()?.getOrNull()
        if (ended != null && ended != known) keep(tenant, ended, Change.ENDED, by = null)
    }

    /** Tried again by [tidy] when the video server is away. */
    private fun close(
        tenant: TenantId,
        id: AppointmentId,
    ) {
        try {
            rooms.close(id)
            work.run(tenant) { book.closed(id) }
        } catch (_: RoomsAway) {
            // The book still says that the room exists.
        }
    }
}
