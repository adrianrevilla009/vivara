package io.github.adrianrevilla009.vivara.chat.domain

import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.parseUuid
import java.util.UUID

@JvmInline
value class ConversationId(
    val value: UUID,
) {
    override fun toString(): String = value.toString()

    companion object {
        fun parse(text: String): ConversationId = ConversationId(parseUuid(text))
    }
}

@JvmInline
value class ReportId(
    val value: UUID,
) {
    override fun toString(): String = value.toString()

    companion object {
        fun parse(text: String): ReportId = ReportId(parseUuid(text))
    }
}

/** The sender's own name for a message or a group. The same name again is the same one, so repeating is harmless. */
@JvmInline
value class SenderKey private constructor(
    val value: String,
) {
    override fun toString(): String = value

    companion object {
        private val FORMAT = Regex("^[A-Za-z0-9._:-]{8,128}$")

        fun of(text: String): SenderKey? = if (FORMAT.matches(text)) SenderKey(text) else null
    }
}

/** The name of a person or a group: 1 to [MAX_LENGTH] characters without control characters. */
@JvmInline
value class Label private constructor(
    val value: String,
) {
    override fun toString(): String = value

    companion object {
        const val MAX_LENGTH = 80

        /** Null when [text] is not a usable name; surrounding spaces are removed. */
        fun of(text: String): Label? =
            text
                .trim()
                .takeIf { it.isNotEmpty() && it.length <= MAX_LENGTH && it.none(Char::isISOControl) }
                ?.let(::Label)
    }
}

/** What somebody wrote, over several lines if they like. It is private, so it is never logged. */
@JvmInline
value class Words private constructor(
    val value: String,
) {
    override fun toString() = "***"

    companion object {
        const val LONGEST_MESSAGE = 2_000
        const val LONGEST_REASON = 500

        fun message(text: String): Words? = of(text, LONGEST_MESSAGE)

        fun reason(text: String): Words? = of(text, LONGEST_REASON)

        private fun of(
            text: String,
            longest: Int,
        ): Words? =
            text
                .trim()
                .takeIf { it.isNotEmpty() && it.codePointCount(0, it.length) <= longest && it.none(::isForbidden) }
                ?.let(::Words)

        private fun isForbidden(char: Char) = char.isISOControl() && char !in "\n\r\t"
    }
}

/** Somebody of the tenant, with a copy of what they are called. */
data class Person(
    val id: ActorId,
    val name: Label,
)
