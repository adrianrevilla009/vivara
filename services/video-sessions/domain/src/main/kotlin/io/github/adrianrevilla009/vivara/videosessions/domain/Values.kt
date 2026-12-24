package io.github.adrianrevilla009.vivara.videosessions.domain

import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.parseUuid
import java.time.DateTimeException
import java.time.ZoneId
import java.util.UUID

@JvmInline
value class AppointmentId(
    val value: UUID,
) {
    override fun toString(): String = value.toString()

    companion object {
        fun parse(text: String): AppointmentId = AppointmentId(parseUuid(text))
    }
}

/** The name of a person or of what they offer: 1 to [MAX_LENGTH] characters without control characters. */
@JvmInline
value class Label private constructor(
    val value: String,
) {
    override fun toString(): String = value

    companion object {
        const val MAX_LENGTH = 80

        /** Null when [text] is not a usable name; surrounding spaces are removed. */
        fun of(text: String): Label? = oneLine(text, MAX_LENGTH)?.let(::Label)
    }
}

/** What a professional wants to know before the session. */
@JvmInline
value class Question private constructor(
    val value: String,
) {
    override fun toString(): String = value

    companion object {
        const val MAX_LENGTH = 200

        fun of(text: String): Question? = oneLine(text, MAX_LENGTH)?.let(::Question)
    }
}

private fun oneLine(
    text: String,
    longest: Int,
): String? =
    text.trim().takeIf {
        it.isNotEmpty() && it.codePointCount(0, it.length) <= longest && it.none(Char::isISOControl)
    }

/** Words of a person over several lines; may be empty. Health data more often than not, so it is never logged. */
@JvmInline
value class FreeText private constructor(
    val value: String,
) {
    override fun toString() = "***"

    companion object {
        const val LONGEST_ANSWER = 1_000
        const val LONGEST_NOTE = 10_000
        val EMPTY = FreeText("")

        fun answer(text: String): FreeText? = of(text, LONGEST_ANSWER)

        fun note(text: String): FreeText? = of(text, LONGEST_NOTE)

        private fun of(
            text: String,
            longest: Int,
        ): FreeText? =
            text
                .trim()
                .takeIf { it.codePointCount(0, it.length) <= longest && it.none(::isForbidden) }
                ?.let(::FreeText)

        private fun isForbidden(char: Char) = char.isISOControl() && char !in "\n\r\t"
    }
}

/** Somebody of the tenant, with a copy of what they are called. */
data class Person(
    val id: ActorId,
    val name: Label,
)

/** Parses an IANA name such as `Europe/Madrid`; offsets like `+02:00` are no zones of a place. */
fun timeZoneOf(name: String): ZoneId? =
    try {
        ZoneId.of(name).takeIf { name in ZoneId.getAvailableZoneIds() }
    } catch (_: DateTimeException) {
        null
    }
