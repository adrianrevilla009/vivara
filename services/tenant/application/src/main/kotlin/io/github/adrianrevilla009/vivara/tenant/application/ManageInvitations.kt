package io.github.adrianrevilla009.vivara.tenant.application

import io.github.adrianrevilla009.vivara.platform.idempotency.Fingerprint
import io.github.adrianrevilla009.vivara.platform.idempotency.IdempotencyKey
import io.github.adrianrevilla009.vivara.platform.kernel.Outcome
import io.github.adrianrevilla009.vivara.platform.kernel.context.RequestContext
import io.github.adrianrevilla009.vivara.platform.kernel.map
import io.github.adrianrevilla009.vivara.platform.kernel.mapError
import io.github.adrianrevilla009.vivara.platform.kernel.paging.Cursor
import io.github.adrianrevilla009.vivara.platform.kernel.paging.Page
import io.github.adrianrevilla009.vivara.platform.kernel.paging.PageSize
import io.github.adrianrevilla009.vivara.platform.kernel.time.TimeSource
import io.github.adrianrevilla009.vivara.tenant.domain.EmailAddress
import io.github.adrianrevilla009.vivara.tenant.domain.Invitation
import io.github.adrianrevilla009.vivara.tenant.domain.InvitationId
import io.github.adrianrevilla009.vivara.tenant.domain.InvitationStatus
import io.github.adrianrevilla009.vivara.tenant.domain.Member
import io.github.adrianrevilla009.vivara.tenant.domain.Permissions
import io.github.adrianrevilla009.vivara.tenant.domain.Refusal
import io.github.adrianrevilla009.vivara.tenant.domain.Role
import io.github.adrianrevilla009.vivara.tenant.domain.refused

/** How members bring others in. */
class ManageInvitations(
    private val access: Access,
    private val stores: Stores,
    private val log: CommandLog,
    private val inviter: Inviter,
    private val time: TimeSource,
) {
    /** Newest first. */
    fun openInvitations(
        context: RequestContext,
        after: InvitationId?,
        size: PageSize,
    ): Outcome<Refusal, Page<Invitation>> =
        access.read(context, Permissions.MEMBERS_READ) { _, _ ->
            val found = stores.invitations.open(time.now(), after, size)
            val next = found.lastOrNull()?.takeIf { found.size == size.value }
            Outcome.success(Page(found, next?.let { Cursor("${it.id}") }))
        }

    /** What may change until a retry is checked only the first time. */
    fun invite(
        context: RequestContext,
        key: IdempotencyKey,
        email: EmailAddress,
        role: Role,
    ): Outcome<Refusal, InvitationId> =
        access.change(context, role.permissionToInvite) { tenant, me ->
            val fingerprint = Fingerprint.of(context.actor, "invite", email.value, role.name)
            log
                .once(tenant.id, key, fingerprint) {
                    val replaced = stores.invitations.pendingFor(email)
                    when {
                        replaced != null && !me.mayInvite(replaced.role) -> refused(Refusal.NOT_ALLOWED)
                        stores.members.withEmail(email) != null -> refused(Refusal.ALREADY_MEMBER)
                        !stores.hasRoom(tenant, role) -> refused(Refusal.LIMIT_REACHED)
                        else -> inviter.invite(tenant, email, role, context.actor).map { "$it" }
                    }
                }.map(InvitationId::parse)
        }

    fun revoke(
        context: RequestContext,
        id: InvitationId,
    ): Outcome<Refusal, Unit> =
        access.change(context, Permissions.MEMBERS_INVITE) { _, me ->
            val invitation = stores.invitations.find(id)?.takeIf { it.status == InvitationStatus.PENDING }
            when {
                invitation == null -> refused(Refusal.NOT_FOUND)
                !me.mayInvite(invitation.role) -> refused(Refusal.NOT_ALLOWED)
                else -> Outcome.success(inviter.revoke(invitation, context.actor))
            }
        }

    private fun Member.mayInvite(invited: Role) = invited.permissionToInvite in role.permissions
}
