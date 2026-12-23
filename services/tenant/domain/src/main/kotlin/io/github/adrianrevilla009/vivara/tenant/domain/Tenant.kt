package io.github.adrianrevilla009.vivara.tenant.domain

import io.github.adrianrevilla009.vivara.platform.kernel.Outcome
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import java.time.DateTimeException
import java.time.Instant
import java.time.ZoneId

/** 1 to [MAX_LENGTH] characters without control characters; surrounding spaces are removed. */
@JvmInline
value class TenantName private constructor(
    val value: String,
) {
    override fun toString(): String = value

    companion object {
        const val MAX_LENGTH = 120

        /** Null when [text] is not a usable name. */
        fun of(text: String): TenantName? {
            val name = text.trim()
            val fits = name.isNotEmpty() && name.codePointCount(0, name.length) <= MAX_LENGTH
            return if (fits && text.none(Char::isISOControl)) TenantName(name) else null
        }
    }
}

enum class TenantType { GYM, CLINIC, SOLO }

enum class TenantStatus { ACTIVE, SUSPENDED }

/** Languages the product speaks. */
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

/** Parses an IANA name such as `Europe/Madrid`; offsets like `+02:00` are no zones of a place. */
fun timeZoneOf(name: String): ZoneId? =
    try {
        ZoneId.of(name).takeIf { name in ZoneId.getAvailableZoneIds() }
    } catch (_: DateTimeException) {
        null
    }

/** What a tenant pays for. A null limit means none. */
enum class Plan(
    val maxStaff: Int?,
    val maxClients: Int?,
) {
    STARTER(maxStaff = 3, maxClients = 50),
    GROWTH(maxStaff = 20, maxClients = 1000),
    UNLIMITED(maxStaff = null, maxClients = null),
    ;

    /** Whether one more [role] fits when [current] people of its kind are members already. */
    fun hasRoomFor(
        role: Role,
        current: Int,
    ): Boolean = limitFor(role)?.let { current < it } != false

    private fun limitFor(role: Role) = if (role.isStaff) maxStaff else maxClients
}

/** A company or an independent professional whose people use the platform. */
data class Tenant(
    val id: TenantId,
    val name: TenantName,
    val type: TenantType,
    val plan: Plan,
    val timeZone: ZoneId,
    val language: Language,
    val status: TenantStatus,
    val createdAt: Instant,
    /** When billing last had something to say about the plan. */
    val planPaidAt: Instant? = null,
) {
    val isActive get() = status == TenantStatus.ACTIVE
}

/** Why a request was refused; expected outcomes, not errors. */
enum class Refusal {
    /** Also when the tenant is suspended or the person is no member: none of it is their business. */
    NOT_ALLOWED,
    NOT_FOUND,
    KEY_REUSED,
    ALREADY_MEMBER,
    LIMIT_REACHED,
    LAST_ADMIN,
    HAS_ADMIN,
    TOO_MANY_INVITATIONS,

    /** Unknown, expired, used or revoked: the answer does not say which. */
    INVITATION_INVALID,
    EMAIL_MISMATCH,
}

fun refused(reason: Refusal): Outcome<Refusal, Nothing> = Outcome.failure(reason)
