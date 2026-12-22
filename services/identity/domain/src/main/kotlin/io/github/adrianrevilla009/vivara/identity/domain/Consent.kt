package io.github.adrianrevilla009.vivara.identity.domain

import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import java.time.Instant
import java.util.UUID

/** What a person can agree to, with the version of the text that is in force. */
enum class Purpose(
    val currentVersion: TextVersion,
    /** Without it the app cannot be used; the others are a free choice. */
    val isRequired: Boolean,
) {
    TERMS(TextVersion(1), isRequired = true),
    PRIVACY_POLICY(TextVersion(1), isRequired = true),
    HEALTH_DATA(TextVersion(1), isRequired = false),
    MARKETING(TextVersion(1), isRequired = false),
}

@JvmInline
value class TextVersion(
    val value: Int,
) {
    init {
        require(value > 0) { "Versions start at 1" }
    }

    override fun toString(): String = value.toString()
}

@JvmInline
value class DecisionId(
    val value: UUID,
) {
    override fun toString(): String = value.toString()
}

/** One yes or no. It is never changed: a new decision follows the old one. */
data class Decision(
    val id: DecisionId,
    val person: ActorId,
    val purpose: Purpose,
    val version: TextVersion,
    val granted: Boolean,
    val at: Instant,
)

/** Where a person stands on one purpose: their last decision, if there is any. */
data class Consent(
    val purpose: Purpose,
    val last: Decision?,
) {
    /** A yes to an older text is no yes to the current one. */
    val isInForce get() = last != null && last.granted && last.version == purpose.currentVersion

    /** Whether deciding this again would add nothing. */
    fun isAlready(
        granted: Boolean,
        version: TextVersion,
    ) = last != null && last.granted == granted && (!granted || last.version == version)
}
