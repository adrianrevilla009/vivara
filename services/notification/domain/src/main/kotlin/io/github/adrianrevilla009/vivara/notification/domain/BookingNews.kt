package io.github.adrianrevilla009.vivara.notification.domain

import java.time.Duration
import java.time.Instant

/** What happened to a booking, as the booking service tells it. */
enum class BookingChange { BOOKED, WAITING, PROMOTED, CANCELLED, LATE_CANCELLED, CLASS_CANCELLED, ATTENDED, MISSED }

data class BookingNews(
    val booking: BookingId,
    val revision: Long,
    val reader: Reader,
    val change: BookingChange,
    val about: ClassFacts,
) {
    /** The messages this calls for, each with the time it is due. */
    fun calls(
        remindBefore: Duration,
        now: Instant,
    ): List<Pair<Kind, Instant>> {
        val atOnce =
            when (change) {
                BookingChange.BOOKED -> Kind.CONFIRMED
                BookingChange.PROMOTED -> Kind.PROMOTED
                BookingChange.CLASS_CANCELLED -> Kind.CLASS_CANCELLED
                else -> null
            }
        // Who books later than the reminder would come hears about the class right now anyway.
        val reminder =
            (about.startsAt - remindBefore).takeIf {
                it > now && (change == BookingChange.BOOKED || change == BookingChange.PROMOTED)
            }
        return listOfNotNull(
            atOnce?.takeIf { now < it.expiry(about) }?.let { it to now },
            reminder?.let { Kind.REMINDER to it },
        )
    }
}
