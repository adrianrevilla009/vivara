package io.github.adrianrevilla009.vivara.notification.domain

import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import java.time.Duration
import java.time.Instant

/** What happened to a booking, as the booking service tells it. */
enum class BookingChange { BOOKED, WAITING, PROMOTED, CANCELLED, LATE_CANCELLED, CLASS_CANCELLED, ATTENDED, MISSED }

/** What happened to a booking, an appointment or a conversation. A newer [revision] outdates earlier plans. */
sealed interface News {
    val booking: BookingId
    val revision: Long
    val readers: List<Reader>
    val about: ClassFacts

    /** The messages this calls for, each with the time it is due. */
    fun calls(
        reader: Reader,
        remindBefore: Duration,
        now: Instant,
    ): List<Pair<Kind, Instant>>
}

data class BookingNews(
    override val booking: BookingId,
    override val revision: Long,
    val reader: Reader,
    val change: BookingChange,
    override val about: ClassFacts,
) : News {
    override val readers get() = listOf(reader)

    override fun calls(
        reader: Reader,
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
        val reminder = Kind.REMINDER.takeIf { change == BookingChange.BOOKED || change == BookingChange.PROMOTED }
        return calls(atOnce, reminder, about, remindBefore, now)
    }
}

/** What happened to an appointment, as the video-sessions service tells it. */
enum class AppointmentChange { BOOKED, CANCELLED, STARTED, ENDED }

data class AppointmentNews(
    override val booking: BookingId,
    override val revision: Long,
    /** The professional and the client. */
    override val readers: List<Reader>,
    /** Who did it; null when nobody of them did. */
    val by: ActorId?,
    val change: AppointmentChange,
    override val about: ClassFacts,
) : News {
    /** Nobody has to be told what they did themselves. */
    override fun calls(
        reader: Reader,
        remindBefore: Duration,
        now: Instant,
    ): List<Pair<Kind, Instant>> {
        val atOnce =
            when (change) {
                AppointmentChange.BOOKED -> Kind.APPOINTMENT_BOOKED
                AppointmentChange.CANCELLED -> Kind.APPOINTMENT_CANCELLED
                AppointmentChange.STARTED, AppointmentChange.ENDED -> null
            }
        val reminder = Kind.APPOINTMENT_REMINDER.takeIf { change == AppointmentChange.BOOKED }
        return calls(atOnce.takeIf { reader.person != by }, reminder, about, remindBefore, now)
    }
}

/** Messages wait for somebody in a conversation, as the chat service tells it. */
data class WaitingNews(
    override val booking: BookingId,
    /** The number of the last message. */
    override val revision: Long,
    val reader: Reader,
    override val about: ClassFacts,
) : News {
    override val readers get() = listOf(reader)

    override fun calls(
        reader: Reader,
        remindBefore: Duration,
        now: Instant,
    ): List<Pair<Kind, Instant>> = calls(Kind.MESSAGES_WAITING, reminder = null, about, remindBefore, now)

    companion object {
        /** Whoever has not looked after this time does not need the message any more. */
        val NEWS_FOR: Duration = Duration.ofDays(1)
    }
}

private fun calls(
    atOnce: Kind?,
    reminder: Kind?,
    about: ClassFacts,
    remindBefore: Duration,
    now: Instant,
): List<Pair<Kind, Instant>> {
    // Who books later than the reminder would come knows about it from right now anyway.
    val remindAt = (about.startsAt - remindBefore).takeIf { it > now }
    return listOfNotNull(
        atOnce?.takeIf { now < it.expiry(about) }?.let { it to now },
        if (reminder != null && remindAt != null) reminder to remindAt else null,
    )
}
