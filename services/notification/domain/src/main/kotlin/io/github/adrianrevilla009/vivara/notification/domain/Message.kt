package io.github.adrianrevilla009.vivara.notification.domain

import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.util.UUID

enum class Channel { EMAIL, PUSH }

enum class Kind {
    /** The person booked a class. */
    CONFIRMED,

    /** The person moved up from the waitlist. */
    PROMOTED,
    CLASS_CANCELLED,
    REMINDER,

    /** Somebody made an appointment with the person. */
    APPOINTMENT_BOOKED,
    APPOINTMENT_CANCELLED,
    APPOINTMENT_REMINDER,

    /** Somebody wrote to the person, who has not read it. */
    MESSAGES_WAITING,
    ;

    /** It moves when the person wants reminders at another time. */
    val isReminder get() = this == REMINDER || this == APPOINTMENT_REMINDER

    /** It can wait for the end of quiet hours. */
    val canWait get() = isReminder || this == MESSAGES_WAITING

    val page
        get() =
            when (this) {
                CONFIRMED, PROMOTED, CLASS_CANCELLED, REMINDER -> Page.BOOKINGS
                APPOINTMENT_BOOKED, APPOINTMENT_CANCELLED, APPOINTMENT_REMINDER -> Page.APPOINTMENTS
                MESSAGES_WAITING -> Page.MESSAGES
            }

    fun expiry(about: ClassFacts): Instant =
        when (this) {
            CLASS_CANCELLED, APPOINTMENT_CANCELLED -> about.startsAt + WORTH_KNOWING
            else -> about.startsAt
        }

    private companion object {
        val WORTH_KNOWING: Duration = Duration.ofDays(1)
    }
}

/** Where in the app somebody finds what a message is about. */
enum class Page { BOOKINGS, APPOINTMENTS, MESSAGES }

enum class MessageState {
    PENDING,
    SENT,

    /** Every attempt failed. It stays until somebody sends it again: the dead letter. */
    FAILED,

    /** What it was about does not hold any more. */
    CANCELLED,

    /** The person does not want it, cannot be reached this way, or it is too late. */
    SKIPPED,
}

@JvmInline
value class MessageId(
    val value: UUID,
) {
    override fun toString() = value.toString()
}

/** A booking of a class, an appointment, or the messages that wait for one person in one conversation. */
@JvmInline
value class BookingId(
    val value: UUID,
) {
    override fun toString() = value.toString()
}

/** The class or appointment a message is about. For messages that wait: who wrote, and until when it is news. */
data class ClassFacts(
    val name: String,
    /** Empty for an appointment, which is on video, and for messages. */
    val place: String,
    val zone: ZoneId,
    val startsAt: Instant,
)

data class Message(
    val id: MessageId,
    val reader: Reader,
    val booking: BookingId,
    val kind: Kind,
    val channel: Channel,
    val about: ClassFacts,
    val dueAt: Instant,
    val state: MessageState = MessageState.PENDING,
    /** Attempts to send it so far, a running one included. */
    val attempts: Int = 0,
) {
    /** Later it is of no use. A cancelled class is worth knowing for another day. */
    val expiresAt: Instant
        get() = kind.expiry(about)

    /** What to do with it at [now], for somebody who is reached through [contact]. */
    fun departure(
        contact: Contact?,
        now: Instant,
    ): Departure {
        val quietUntil =
            contact
                ?.preferences
                ?.quiet
                ?.takeIf { kind.canWait }
                ?.endAfter(now, contact.zone)
        return when {
            now >= expiresAt -> Departure.Skip
            contact == null || !contact.preferences.allows(channel) -> Departure.Skip
            quietUntil != null && quietUntil < about.startsAt -> Departure.Wait(quietUntil)
            else -> Departure.Go(contact)
        }
    }

    /** The next attempt after one that failed at [now], or null when that was the last. */
    fun retryAt(now: Instant): Instant? = PAUSES.getOrNull(attempts - 1)?.let { now + it }?.takeIf { it < expiresAt }

    companion object {
        /** Five attempts over a bit more than three hours. */
        val PAUSES: List<Duration> =
            listOf(Duration.ofMinutes(1), Duration.ofMinutes(10), Duration.ofMinutes(45), Duration.ofMinutes(150))
    }
}

sealed interface Departure {
    data object Skip : Departure

    data class Wait(
        val until: Instant,
    ) : Departure

    data class Go(
        val contact: Contact,
    ) : Departure
}
