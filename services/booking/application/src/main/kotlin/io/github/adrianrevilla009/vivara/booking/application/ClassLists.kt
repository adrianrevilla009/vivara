package io.github.adrianrevilla009.vivara.booking.application

import io.github.adrianrevilla009.vivara.booking.domain.Changed
import io.github.adrianrevilla009.vivara.booking.domain.ClassSession
import io.github.adrianrevilla009.vivara.booking.domain.Roster
import io.github.adrianrevilla009.vivara.booking.domain.RosterRefusal
import io.github.adrianrevilla009.vivara.booking.domain.SessionId
import io.github.adrianrevilla009.vivara.booking.domain.SessionStatus
import io.github.adrianrevilla009.vivara.platform.kernel.Outcome
import io.github.adrianrevilla009.vivara.platform.kernel.flatMap
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.kernel.map
import io.github.adrianrevilla009.vivara.platform.kernel.time.TimeSource

/** Opens the list of a class with its lock, and stores and announces what changed. Use it inside [Work]. */
class ClassLists(
    private val sessions: Sessions,
    private val bookings: Bookings,
    private val events: BookingEvents,
    private val till: Till,
    private val time: TimeSource,
) {
    /** Everything the change returns is stored; a refusal stores nothing. */
    fun change(
        tenant: TenantId,
        id: SessionId,
        change: (Roster) -> Outcome<RosterRefusal, List<Changed>>,
    ): Outcome<Refusal, List<Changed>> =
        open(id).flatMap { roster ->
            change(roster).asRefusal().map { changes -> changes.onEach { store(tenant, roster.session, it) } }
        }

    /** The class does not take place; everybody who booked it is told. */
    fun callOff(
        tenant: TenantId,
        id: SessionId,
    ): Outcome<Refusal, List<Changed>> =
        change(tenant, id, Roster::callOff).map { it.also { sessions.save(id, SessionStatus.CANCELLED) } }

    /** In one order, so that two who lock several classes never wait for each other. */
    fun callOff(
        tenant: TenantId,
        planned: List<ClassSession>,
    ) = planned.sortedBy { it.id.value }.forEach { callOff(tenant, it.id) }

    fun complete(
        tenant: TenantId,
        id: SessionId,
    ): Outcome<Refusal, List<Changed>> =
        change(tenant, id) { it.complete(time.now()) }.map { it.also { sessions.save(id, SessionStatus.COMPLETED) } }

    private fun open(id: SessionId): Outcome<Refusal, Roster> =
        sessions.lock(id)?.let { Outcome.success(Roster(it, bookings.of(id))) } ?: refused(Refusal.NOT_FOUND)

    private fun store(
        tenant: TenantId,
        session: ClassSession,
        changed: Changed,
    ) {
        bookings.save(changed.booking)
        val now = time.now()
        events.changed(tenant, session, changed, now)
        changed.credits?.let { till.ask(tenant, changed.booking, it, session.rules.credits, now) }
    }
}
