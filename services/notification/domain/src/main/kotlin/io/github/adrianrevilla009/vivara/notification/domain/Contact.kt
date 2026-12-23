package io.github.adrianrevilla009.vivara.notification.domain

import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import java.time.Duration
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId

/** The languages messages are written in. */
enum class Language(
    val tag: String,
) {
    SPANISH("es"),
    ENGLISH("en"),
    ;

    companion object {
        fun of(tag: String): Language? = entries.find { it.tag == tag }
    }
}

/** An address a person has proved to be theirs. Never logged. */
@JvmInline
value class EmailAddress(
    val value: String,
) {
    init {
        require(value.length <= LONGEST && FORMAT.matches(value)) { "No email address" }
    }

    override fun toString() = "***"

    companion object {
        private const val LONGEST = 254
        private val FORMAT = Regex("[^\\s@<>,;\"]+@[^\\s@<>,;\"]+")

        fun of(text: String): EmailAddress? = runCatching { EmailAddress(text) }.getOrNull()
    }
}

/** Hours of the day without reminders; they may go past midnight. */
data class QuietHours(
    val from: LocalTime,
    val to: LocalTime,
) {
    init {
        require(from != to) { "Quiet hours need a length" }
    }

    /** When the quiet hours around [at] end, or null when it is not quiet then. */
    fun endAfter(
        at: Instant,
        zone: ZoneId,
    ): Instant? {
        val local = at.atZone(zone)
        val time = local.toLocalTime()
        val overnight = from > to
        val quiet = if (overnight) time >= from || time < to else time >= from && time < to
        val day = if (overnight && time >= from) local.toLocalDate().plusDays(1) else local.toLocalDate()
        return if (quiet) day.atTime(to).atZone(zone).toInstant() else null
    }
}

data class Preferences(
    val email: Boolean = true,
    val push: Boolean = true,
    val quiet: QuietHours? = NIGHT,
    /** How long before a class the reminder comes. */
    val remindBefore: Duration = Duration.ofDays(1),
) {
    init {
        require(remindBefore in SHORTEST..LONGEST) { "A reminder comes one to 72 hours before" }
    }

    fun allows(channel: Channel) =
        when (channel) {
            Channel.EMAIL -> email
            Channel.PUSH -> push
        }

    companion object {
        private val SHORTEST = Duration.ofHours(1)
        private val LONGEST = Duration.ofDays(3)
        private val NIGHT = QuietHours(LocalTime.parse("22:00"), LocalTime.parse("08:00"))
    }
}

/** A person in one tenant. */
data class Reader(
    val tenant: TenantId,
    val person: ActorId,
)

/** How to reach a reader, as their own sign-in told. */
data class Contact(
    val email: EmailAddress?,
    val language: Language,
    val zone: ZoneId,
    val preferences: Preferences = Preferences(),
)
