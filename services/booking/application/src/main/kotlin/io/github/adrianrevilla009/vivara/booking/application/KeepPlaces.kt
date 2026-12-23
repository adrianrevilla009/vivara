package io.github.adrianrevilla009.vivara.booking.application

import io.github.adrianrevilla009.vivara.booking.domain.BookingRules
import io.github.adrianrevilla009.vivara.booking.domain.Capacity
import io.github.adrianrevilla009.vivara.booking.domain.ClassType
import io.github.adrianrevilla009.vivara.booking.domain.ClassTypeId
import io.github.adrianrevilla009.vivara.booking.domain.Label
import io.github.adrianrevilla009.vivara.booking.domain.Location
import io.github.adrianrevilla009.vivara.booking.domain.LocationId
import io.github.adrianrevilla009.vivara.booking.domain.Policy
import io.github.adrianrevilla009.vivara.booking.domain.Room
import io.github.adrianrevilla009.vivara.booking.domain.RoomId
import io.github.adrianrevilla009.vivara.platform.idempotency.IdempotencyKey
import io.github.adrianrevilla009.vivara.platform.kernel.Outcome
import io.github.adrianrevilla009.vivara.platform.kernel.context.RequestContext
import io.github.adrianrevilla009.vivara.platform.kernel.id.UuidV7
import io.github.adrianrevilla009.vivara.platform.kernel.map
import io.github.adrianrevilla009.vivara.platform.kernel.time.TimeSource
import java.time.Duration
import java.time.LocalDate
import java.time.ZoneId

/** A place with its rooms, as people see it. */
data class Site(
    val location: Location,
    val rooms: List<Room>,
    val closed: List<LocalDate>,
)

data class NewClassType(
    val name: Label,
    val length: Duration,
    val capacity: Capacity,
    val rules: BookingRules,
)

/** What classes need before anybody plans them: places, types and rules. */
class KeepPlaces(
    private val work: Work,
    private val planning: Planning,
    private val plans: Plans,
    private val trail: Trail,
    time: TimeSource,
) {
    private val ids = UuidV7(time)

    /** Everybody in the tenant may see where classes take place. */
    fun sites(context: RequestContext): List<Site> =
        work.run(context.tenantId) {
            val rooms = plans.places.rooms().groupBy { it.location }
            plans.places.locations().map {
                Site(it, rooms[it.id].orEmpty(), plans.places.closedDays(it.id).sorted())
            }
        }

    fun types(context: RequestContext): List<ClassType> = work.run(context.tenantId) { plans.types.all() }

    fun policy(context: RequestContext): Policy = work.run(context.tenantId) { plans.policies.current() }

    fun setPolicy(
        context: RequestContext,
        policy: Policy,
    ): Outcome<Refusal, Unit> =
        context.ifMay(CLASSES_MANAGE) {
            work.run(context.tenantId) {
                plans.policies.set(policy)
                val details = mapOf("mostUpcoming" to "${policy.mostUpcoming}", "strikes" to "${policy.strikes}")
                trail.record(context.tenantId, context.actor, "policy.changed", "policy" to "booking", details)
                Outcome.success(Unit)
            }
        }

    fun addLocation(
        context: RequestContext,
        key: IdempotencyKey,
        name: Label,
        zone: ZoneId,
    ): Outcome<Refusal, LocationId> =
        planning
            .once(context, key, "add-location", "$name", "$zone") {
                if (plans.places.locations().size >= MOST_LOCATIONS) {
                    refused(Refusal.LIMIT_REACHED)
                } else {
                    val id = LocationId(ids.next())
                    plans.places.add(Location(id, name, zone))
                    Outcome.success("$id")
                }
            }.map(LocationId::parse)

    fun addRoom(
        context: RequestContext,
        key: IdempotencyKey,
        location: LocationId,
        name: Label,
        capacity: Capacity,
    ): Outcome<Refusal, RoomId> =
        planning
            .once(context, key, "add-room", "$location", "$name", "$capacity") {
                when {
                    plans.places.locations().none { it.id == location } -> {
                        refused(Refusal.NOT_FOUND)
                    }

                    plans.places.rooms().size >= MOST_ROOMS -> {
                        refused(Refusal.LIMIT_REACHED)
                    }

                    else -> {
                        val id = RoomId(ids.next())
                        plans.places.add(Room(id, location, name, capacity))
                        Outcome.success("$id")
                    }
                }
            }.map(RoomId::parse)

    fun addType(
        context: RequestContext,
        key: IdempotencyKey,
        new: NewClassType,
    ): Outcome<Refusal, ClassTypeId> =
        planning
            .once(context, key, "add-class-type", "$new") {
                if (plans.types.all().size >= MOST_TYPES) {
                    refused(Refusal.LIMIT_REACHED)
                } else {
                    val id = ClassTypeId(ids.next())
                    plans.types.add(ClassType(id, new.name, new.length, new.capacity, new.rules))
                    Outcome.success("$id")
                }
            }.map(ClassTypeId::parse)

    companion object {
        const val MOST_LOCATIONS = 50
        const val MOST_ROOMS = 200
        const val MOST_TYPES = 100
    }
}
