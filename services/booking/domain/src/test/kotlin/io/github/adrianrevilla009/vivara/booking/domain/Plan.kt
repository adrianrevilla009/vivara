package io.github.adrianrevilla009.vivara.booking.domain

import io.github.adrianrevilla009.vivara.platform.kernel.id.UuidV7
import java.time.Duration
import java.time.LocalTime
import java.time.ZoneId

/** Samples for the tests of the domain. */
object Plan {
    val MADRID: ZoneId = ZoneId.of("Europe/Madrid")
    val SIX: LocalTime = LocalTime.of(18, 0)

    fun label(text: String) = checkNotNull(Label.of(text))

    fun seats(count: Int) = checkNotNull(Capacity.of(count))

    fun slot(
        capacity: Int = 10,
        rules: BookingRules = BookingRules(Duration.ofDays(7), Duration.ofHours(12), waitlist = 5),
        room: Int = 20,
        zone: ZoneId = MADRID,
    ): Slot {
        val location = Location(LocationId(UuidV7.generate()), label("Centro"), zone)
        val type = ClassType(ClassTypeId(UuidV7.generate()), label("Yoga"), Duration.ofHours(1), seats(capacity), rules)
        return Slot(type, location, Room(RoomId(UuidV7.generate()), location.id, label("Sala"), seats(room)), null)
    }
}
