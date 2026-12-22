package io.github.adrianrevilla009.vivara.tenant.domain

import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.kernel.id.parseUuid
import java.security.MessageDigest
import java.time.Duration
import java.time.Instant
import java.util.UUID

@JvmInline
value class InvitationId(
    val value: UUID,
) {
    override fun toString(): String = value.toString()

    companion object {
        fun parse(text: String): InvitationId = InvitationId(parseUuid(text))
    }
}

/** What the link in the email carries. Whoever has it can accept, so it is never stored or logged. */
class InvitationToken(
    val tenantId: TenantId,
    val invitationId: InvitationId,
    private val secret: String,
) {
    /** For the link only. */
    fun reveal() = "$tenantId.$invitationId.$secret"

    fun hash(): String {
        val hash = MessageDigest.getInstance("SHA-256").digest(secret.toByteArray())
        return hash.joinToString("") { "%02x".format(it) }
    }

    override fun toString() = "InvitationToken($invitationId)"

    companion object {
        private const val PARTS = 3

        /** Null when [text] does not look like a token. */
        fun parse(text: String): InvitationToken? {
            val parts = text.split('.')
            return try {
                if (parts.size == PARTS && parts[2].isNotEmpty()) {
                    InvitationToken(TenantId.parse(parts[0]), InvitationId.parse(parts[1]), parts[2])
                } else {
                    null
                }
            } catch (_: IllegalArgumentException) {
                null
            }
        }
    }
}

/** A revoked invitation is deleted. */
enum class InvitationStatus { PENDING, ACCEPTED }

data class Invitation(
    val id: InvitationId,
    val tenantId: TenantId,
    val email: EmailAddress,
    val role: Role,
    val secretHash: String,
    val status: InvitationStatus,
    val expiresAt: Instant,
    /** Null when an operator sent it. */
    val invitedBy: ActorId?,
) {
    fun isOpen(now: Instant) = status == InvitationStatus.PENDING && now < expiresAt

    fun matches(token: InvitationToken) = MessageDigest.isEqual(secretHash.toByteArray(), token.hash().toByteArray())

    companion object {
        val VALIDITY: Duration = Duration.ofDays(7)

        /** Per tenant; keeps a member from mailing the world. */
        const val MAX_OPEN = 200
    }
}
