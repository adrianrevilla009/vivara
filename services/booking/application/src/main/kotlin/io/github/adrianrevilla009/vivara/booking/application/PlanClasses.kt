package io.github.adrianrevilla009.vivara.booking.application

import io.github.adrianrevilla009.vivara.booking.domain.BookingRules
import io.github.adrianrevilla009.vivara.booking.domain.ClassSession
import io.github.adrianrevilla009.vivara.booking.domain.ClassTypeId
import io.github.adrianrevilla009.vivara.booking.domain.Instructor
import io.github.adrianrevilla009.vivara.booking.domain.LocationId
import io.github.adrianrevilla009.vivara.booking.domain.RoomId
import io.github.adrianrevilla009.vivara.booking.domain.SessionId
import io.github.adrianrevilla009.vivara.booking.domain.Slot
import io.github.adrianrevilla009.vivara.booking.domain.WeeklyClass
import io.github.adrianrevilla009.vivara.booking.domain.WeeklyClassId
import io.github.adrianrevilla009.vivara.platform.idempotency.IdempotencyKey
import io.github.adrianrevilla009.vivara.platform.kernel.Outcome
import io.github.adrianrevilla009.vivara.platform.kernel.context.RequestContext
import io.github.adrianrevilla009.vivara.platform.kernel.flatMap
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.kernel.id.UuidV7
import io.github.adrianrevilla009.vivara.platform.kernel.map
import io.github.adrianrevilla009.vivara.platform.kernel.time.TimeSource
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.Period

/** Which class takes place where, and with whom. */
data class Placement(
    val type: ClassTypeId,
    val room: RoomId,
    val instructor: Instructor?,
)

data class NewWeeklyClass(
    val placement: Placement,
    val day: DayOfWeek,
    val time: LocalTime,
    val from: LocalDate,
    val until: LocalDate?,
)

data class NewSession(
    val placement: Placement,
    val date: LocalDate,
    val time: LocalTime,
)

/** The weekly plan, single classes and closed days. */
class PlanClasses(
    private val work: Work,
    private val planning: Planning,
    private val plans: Plans,
    private val lists: ClassLists,
    private val trail: Trail,
    private val time: TimeSource,
) {
    private val ids = UuidV7(time)

    fun weekly(context: RequestContext): Outcome<Refusal, List<WeeklyClass>> =
        context.ifMay(CLASSES_MANAGE) { work.run(context.tenantId) { Outcome.success(plans.weekly.all()) } }

    /** Plans one class. */
    fun addSession(
        context: RequestContext,
        key: IdempotencyKey,
        new: NewSession,
    ): Outcome<Refusal, SessionId> =
        planning
            .once(context, key, "add-session", "$new") {
                slot(new.placement).flatMap { slot ->
                    val session = slot.session(SessionId(ids.next()), new.date, new.time)
                    when {
                        session.hasStarted(time.now()) -> refused(Refusal.STARTED)
                        new.date in plans.places.closedDays(session.location) -> refused(Refusal.DAY_CLOSED)
                        plans.sessions.clashes(session) || !plans.sessions.add(session) -> refused(Refusal.CLASH)
                        else -> Outcome.success("${session.id}")
                    }
                }
            }.map(SessionId::parse)

    /** Plans a class for every week; its next classes exist at once. */
    fun addWeekly(
        context: RequestContext,
        key: IdempotencyKey,
        new: NewWeeklyClass,
    ): Outcome<Refusal, WeeklyClassId> =
        planning
            .once(context, key, "add-weekly-class", "$new") {
                slot(new.placement).flatMap { slot ->
                    val weekly = WeeklyClass(WeeklyClassId(ids.next()), slot, new.day, new.time, new.from, new.until)
                    val next = next(weekly)
                    val others = plans.weekly.all()
                    when {
                        others.size >= MOST_WEEKLY -> {
                            refused(Refusal.LIMIT_REACHED)
                        }

                        others.any(weekly::clashes) || next.any(plans.sessions::clashes) -> {
                            refused(Refusal.CLASH)
                        }

                        else -> {
                            plans.weekly.add(weekly)
                            next.forEach(plans.sessions::add)
                            Outcome.success("${weekly.id}")
                        }
                    }
                }
            }.map(WeeklyClassId::parse)

    /** The weekly class ends now; those already planned are called off. */
    fun endWeekly(
        context: RequestContext,
        id: WeeklyClassId,
    ): Outcome<Refusal, Unit> =
        planning.change(context) {
            if (plans.weekly.find(id) == null) {
                refused(Refusal.NOT_FOUND)
            } else {
                plans.weekly.remove(id)
                lists.callOff(context.tenantId, plans.sessions.comingOf(id, time.now()))
                trail.record(context.tenantId, context.actor, "weekly-class.ended", "weekly-class" to "$id", emptyMap())
                Outcome.success(Unit)
            }
        }

    /** No class takes place at a location that day; those already planned are called off. */
    fun close(
        context: RequestContext,
        id: LocationId,
        date: LocalDate,
    ): Outcome<Refusal, Unit> =
        planning.change(context) {
            if (plans.places.locations().none { it.id == id }) {
                refused(Refusal.NOT_FOUND)
            } else {
                plans.places.close(id, date)
                val planned = plans.sessions.comingAt(id, time.now()).filter { it.date == date }
                lists.callOff(context.tenantId, planned)
                val details = mapOf("date" to "$date")
                trail.record(context.tenantId, context.actor, "location.closed", "location" to "$id", details)
                Outcome.success(Unit)
            }
        }

    /** Weekly classes take place again from the next planning on; those called off stay so. */
    fun reopen(
        context: RequestContext,
        id: LocationId,
        date: LocalDate,
    ): Outcome<Refusal, Unit> =
        planning.change(context) {
            plans.places.reopen(id, date)
            Outcome.success(Unit)
        }

    /** Turns weekly classes into the sessions of the next weeks. Repeating it changes nothing. */
    fun planAhead(tenant: TenantId) {
        work.run(tenant) {
            plans.places.lockPlanning(tenant)
            // A class planned by hand may be in the way; it stays, and this one is left out.
            plans.weekly
                .all()
                .flatMap(::next)
                .forEach(plans.sessions::add)
        }
    }

    private fun next(weekly: WeeklyClass): List<ClassSession> {
        val location = weekly.slot.location
        val now = time.now()
        val today = now.atZone(location.zone).toLocalDate()
        return weekly
            .dates(today, today + AHEAD, plans.places.closedDays(location.id))
            .map { weekly.slot.session(SessionId(ids.next()), it, weekly.time, weekly.id) }
            .filterNot { it.hasStarted(now) }
    }

    private fun slot(placement: Placement): Outcome<Refusal, Slot> {
        val type = plans.types.find(placement.type)
        val site = plans.places.site(placement.room)
        return when {
            type == null -> refused(Refusal.NO_SUCH_TYPE)
            site == null -> refused(Refusal.NO_SUCH_ROOM)
            else -> Outcome.success(Slot(type, site.first, site.second, placement.instructor))
        }
    }

    companion object {
        /** One day more than the longest booking window, so that nobody waits for the next planning. */
        private val AHEAD = BookingRules.LONGEST_WINDOW.plusDays(1).let { Period.ofDays(it.toDays().toInt()) }
        const val MOST_WEEKLY = 500
    }
}
