package io.github.adrianrevilla009.vivara.integration.domain

import java.net.URI
import java.time.Duration
import java.time.Instant
import java.util.UUID

@JvmInline
value class WebhookId(
    val value: UUID,
) {
    override fun toString(): String = value.toString()
}

/** Where messages go. Whether the host may be called is decided when it is called, because names can move. */
@JvmInline
value class Address(
    val value: URI,
) {
    init {
        require(value.toString().length <= MAX_LENGTH) { "The address is too long" }
        require(value.scheme == "https" || value.scheme == "http") { "Only web addresses" }
        require(!value.host.isNullOrBlank() && value.userInfo == null && value.fragment == null) {
            "The address needs a host, and no password or fragment"
        }
    }

    override fun toString(): String = value.toString()

    companion object {
        const val MAX_LENGTH = 500

        fun parse(text: String) = Address(URI(text))
    }
}

/** What a tenant can hear of. The names are part of the public API. */
enum class Topic(
    val key: String,
) {
    MEMBER("member.changed"),
    BOOKING("booking.changed"),
    APPOINTMENT("appointment.changed"),
}

/** The address of a tenant's own tool, which hears of [topics]. */
data class Webhook(
    val id: WebhookId,
    val address: Address,
    val topics: Set<Topic>,
    val createdAt: Instant,
    /** Since when every message failed; null while they arrive. */
    val failingSince: Instant? = null,
    /** It failed for too long and hears nothing until somebody switches it on. */
    val isOff: Boolean = false,
) {
    init {
        require(topics.isNotEmpty()) { "A webhook without topics hears nothing" }
    }

    fun arrived() = copy(failingSince = null)

    fun failed(now: Instant): Webhook {
        val since = failingSince ?: now
        return copy(failingSince = since, isOff = isOff || since + PATIENCE <= now)
    }

    fun switchedOn() = copy(failingSince = null, isOff = false)

    companion object {
        const val MOST = 5
        val PATIENCE: Duration = Duration.ofDays(3)
    }
}
