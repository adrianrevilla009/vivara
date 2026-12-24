package io.github.adrianrevilla009.vivara.tenant.application

import io.github.adrianrevilla009.vivara.platform.kernel.Outcome
import io.github.adrianrevilla009.vivara.platform.kernel.context.Actor
import io.github.adrianrevilla009.vivara.platform.kernel.context.Permission
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.UuidV7
import io.github.adrianrevilla009.vivara.platform.kernel.time.TimeSource
import io.github.adrianrevilla009.vivara.tenant.domain.EmailAddress
import io.github.adrianrevilla009.vivara.tenant.domain.Invitation
import io.github.adrianrevilla009.vivara.tenant.domain.InvitationId
import io.github.adrianrevilla009.vivara.tenant.domain.InvitationStatus
import io.github.adrianrevilla009.vivara.tenant.domain.InvitationToken
import io.github.adrianrevilla009.vivara.tenant.domain.Refusal
import io.github.adrianrevilla009.vivara.tenant.domain.Role
import io.github.adrianrevilla009.vivara.tenant.domain.Tenant
import io.github.adrianrevilla009.vivara.tenant.domain.refused
import java.time.temporal.ChronoUnit

/** Stores an invitation and mails its link; a failed delivery undoes the transaction it runs in. */
class Inviter(
    private val invitations: Invitations,
    private val mail: InvitationMail,
    private val sent: SentMails,
    private val secrets: Secrets,
    private val trail: Trail,
    private val time: TimeSource,
) {
    private val ids = UuidV7(time)

    /** Replaces an open invitation of the same address, whose link then stops working. */
    fun invite(
        tenant: Tenant,
        email: EmailAddress,
        role: Role,
        by: Actor,
    ): Outcome<Refusal, InvitationId> {
        invitations.removeExpired(time.now())
        val replaced = invitations.pendingFor(email)
        val full = replaced == null && invitations.countOpen(time.now()) >= Invitation.MAX_OPEN
        if (full || !sent.mayLeave(email, time.now(), MAILS_A_DAY)) return refused(Refusal.TOO_MANY_INVITATIONS)
        replaced?.let { revoke(it, by) }
        val token = InvitationToken(tenant.id, InvitationId(ids.next()), secrets.next())
        val invitation =
            Invitation(
                id = token.invitationId,
                tenantId = tenant.id,
                email = email,
                role = role,
                secretHash = token.hash(),
                status = InvitationStatus.PENDING,
                expiresAt = time.now().plus(Invitation.VALIDITY).truncatedTo(ChronoUnit.MILLIS),
                invitedBy = (by as? Actor.User)?.id,
            )
        invitations.add(invitation)
        trail.record(tenant.id, by, "invitation.sent", "invitation" to "${invitation.id}", mapOf("role" to role.name))
        // Last, so that as little as possible can still fail once the mail is out.
        mail.send(invitation, tenant, token)
        return Outcome.success(invitation.id)
    }

    /** The row goes, and with it the address of someone who never joined. */
    fun revoke(
        invitation: Invitation,
        by: Actor,
    ) {
        invitations.remove(invitation.id)
        val target = "invitation" to "${invitation.id}"
        trail.record(invitation.tenantId, by, "invitation.revoked", target, emptyMap())
    }

    /** Takes back what [inviter] sent and could not send with [permissions], so nobody leaves a door open. */
    fun revokeBeyond(
        permissions: Set<Permission>,
        inviter: ActorId,
        by: Actor,
    ) = invitations.pendingBy(inviter).filter { it.role.permissionToInvite !in permissions }.forEach { revoke(it, by) }

    companion object {
        /** More to one address is no invitation any more. */
        val MAILS_A_DAY = MailLimit(toOneAddress = 5, toAll = 300)
    }
}
