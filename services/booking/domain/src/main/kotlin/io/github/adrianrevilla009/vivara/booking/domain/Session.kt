package io.github.adrianrevilla009.vivara.booking.domain

import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/** Who gives a class; the name is a copy of what staff call them. */
data class Instructor(
    val person: ActorId,
    val name: Label,
)

enum class SessionStatus {
    SCHEDULED,
    CANCELLED,

    /** The class list is closed: who was not there missed it. */
    COMPLETED,
}

/** One class on one day. What it says about its type and place is a copy, so that later changes do not touch it. */
data class ClassSession(
    val id: SessionId,
    val type: ClassTypeId,
    val name: Label,
    val location: LocationId,
    val place: Label,
    val zone: ZoneId,
    val room: RoomId,
    val instructor: Instructor?,
    val startsAt: Instant,
    val endsAt: Instant,
    val capacity: Capacity,
    val rules: BookingRules,
    /** Null for a class planned on its own. */
    val weekly: WeeklyClassId?,
    val status: SessionStatus = SessionStatus.SCHEDULED,
) {
    val date: LocalDate get() = startsAt.atZone(zone).toLocalDate()

    fun hasStarted(now: Instant) = now >= startsAt
}

/** Where, when and with whom a class of a type takes place. */
data class Slot(
    val type: ClassType,
    val location: Location,
    val room: Room,
    val instructor: Instructor?,
) {
    init {
        require(room.location == location.id) { "The room is somewhere else" }
    }

    /**
     * The class that begins at [time] on [date] there. A time that a clock change
     * skips moves on by the length of the gap; one that comes twice is the first.
     */
    fun session(
        id: SessionId,
        date: LocalDate,
        time: LocalTime,
        weekly: WeeklyClassId? = null,
    ): ClassSession {
        val start = date.atTime(time).atZone(location.zone).toInstant()
        return ClassSession(
            id = id,
            type = type.id,
            name = type.name,
            location = location.id,
            place = location.name,
            zone = location.zone,
            room = room.id,
            instructor = instructor,
            startsAt = start,
            endsAt = start + type.length,
            capacity = minOf(type.capacity, room.capacity, compareBy(Capacity::value)),
            rules = type.rules,
            weekly = weekly,
        )
    }
}

/** A class that repeats every week at the same local time. */
data class WeeklyClass(
    val id: WeeklyClassId,
    val slot: Slot,
    val day: DayOfWeek,
    val time: LocalTime,
    val from: LocalDate,
    /** The last day it may take place; null for no end. */
    val until: LocalDate?,
) {
    init {
        require(until == null || until >= from) { "It ends before it begins" }
    }

    /** Days it takes place on, from [first] to [last], without the days its location is [closed]. */
    fun dates(
        first: LocalDate,
        last: LocalDate,
        closed: Set<LocalDate>,
    ): List<LocalDate> {
        val start = maxOf(first, from)
        val end = listOfNotNull(last, until).min()
        val offset = Math.floorMod(day.value - start.dayOfWeek.value, DAYS_A_WEEK).toLong()
        return generateSequence(start.plusDays(offset)) { it.plusWeeks(1) }
            .takeWhile { it <= end }
            .filterNot { it in closed }
            .toList()
    }

    /** Whether both need the same room or instructor at the same time of some week. */
    fun clashes(other: WeeklyClass): Boolean {
        val sameRoom = slot.room.id == other.slot.room.id
        val sameInstructor = slot.instructor != null && slot.instructor.person == other.slot.instructor?.person
        val sameWeeks = from <= (other.until ?: LocalDate.MAX) && other.from <= (until ?: LocalDate.MAX)
        val after = Math.floorMod(minuteOfWeek - other.minuteOfWeek, MINUTES_A_WEEK)
        val sameTime =
            after <
                other.slot.type.length
                    .toMinutes() || MINUTES_A_WEEK - after < slot.type.length.toMinutes()
        return (sameRoom || sameInstructor) && sameWeeks && sameTime
    }

    private val minuteOfWeek get() = day.ordinal * MINUTES_A_DAY + time.toSecondOfDay() / SECONDS_A_MINUTE

    private companion object {
        const val DAYS_A_WEEK = 7
        const val SECONDS_A_MINUTE = 60
        const val MINUTES_A_DAY = 1_440
        const val MINUTES_A_WEEK = DAYS_A_WEEK * MINUTES_A_DAY
    }
}
