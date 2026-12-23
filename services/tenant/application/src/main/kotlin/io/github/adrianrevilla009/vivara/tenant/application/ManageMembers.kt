package io.github.adrianrevilla009.vivara.tenant.application

import io.github.adrianrevilla009.vivara.platform.kernel.Outcome
import io.github.adrianrevilla009.vivara.platform.kernel.context.RequestContext
import io.github.adrianrevilla009.vivara.platform.kernel.paging.Cursor
import io.github.adrianrevilla009.vivara.platform.kernel.paging.Page
import io.github.adrianrevilla009.vivara.platform.kernel.paging.PageSize
import io.github.adrianrevilla009.vivara.tenant.domain.Member
import io.github.adrianrevilla009.vivara.tenant.domain.MemberId
import io.github.adrianrevilla009.vivara.tenant.domain.Permissions
import io.github.adrianrevilla009.vivara.tenant.domain.Refusal
import io.github.adrianrevilla009.vivara.tenant.domain.Role
import io.github.adrianrevilla009.vivara.tenant.domain.Tenant
import io.github.adrianrevilla009.vivara.tenant.domain.refused

/** The tenant as one of its members sees it. */
data class Overview(
    val tenant: Tenant,
    val me: Member,
    val usage: Usage,
)

/** What members see and change about each other. */
class ManageMembers(
    private val access: Access,
    private val stores: Stores,
    private val inviter: Inviter,
    private val announce: Announcer,
) {
    fun overview(context: RequestContext): Outcome<Refusal, Overview> =
        access.read(context, Permissions.TENANT_READ) { tenant, me ->
            Outcome.success(Overview(tenant, me, stores.members.usage()))
        }

    fun list(
        context: RequestContext,
        after: MemberId?,
        size: PageSize,
        filter: MemberFilter = MemberFilter(),
    ): Outcome<Refusal, Page<Member>> =
        access.read(context, Permissions.MEMBERS_READ) { _, _ ->
            val found = stores.members.page(after, size, filter)
            val last = found.lastOrNull()?.takeIf { found.size == size.value }
            Outcome.success(Page(found, last?.let { Cursor(it.id.toString()) }))
        }

    fun changeRole(
        context: RequestContext,
        id: MemberId,
        role: Role,
    ): Outcome<Refusal, Unit> =
        access.change(context, Permissions.MEMBERS_MANAGE) { tenant, _ ->
            val member = stores.members.find(id)
            when {
                member == null -> {
                    refused(Refusal.NOT_FOUND)
                }

                member.role == role -> {
                    Outcome.success(Unit)
                }

                isLastAdmin(member) -> {
                    refused(Refusal.LAST_ADMIN)
                }

                member.role.isStaff != role.isStaff && !stores.hasRoom(tenant, role) -> {
                    refused(Refusal.LIMIT_REACHED)
                }

                else -> {
                    val changed = member.copy(role = role)
                    stores.members.save(changed)
                    inviter.revokeBeyond(role.permissions, member.person, context.actor)
                    announce.member(changed, MemberChange.ROLE_CHANGED, context.actor, "member.role-changed")
                    Outcome.success(Unit)
                }
            }
        }

    /** Removes a member; everybody may remove themselves. */
    fun remove(
        context: RequestContext,
        id: MemberId,
    ): Outcome<Refusal, Unit> =
        access.change(context, permission = null) { _, me ->
            val member = if (me.id == id) me else stores.members.find(id)
            when {
                me.id != id && Permissions.MEMBERS_MANAGE !in me.role.permissions -> {
                    refused(Refusal.NOT_ALLOWED)
                }

                member == null -> {
                    refused(Refusal.NOT_FOUND)
                }

                isLastAdmin(member) -> {
                    refused(Refusal.LAST_ADMIN)
                }

                else -> {
                    stores.members.remove(id)
                    stores.invitations.forget(member.email)
                    inviter.revokeBeyond(emptySet(), member.person, context.actor)
                    val action = if (me.id == id) "member.left" else "member.removed"
                    announce.member(member, MemberChange.REMOVED, context.actor, action)
                    Outcome.success(Unit)
                }
            }
        }

    private fun isLastAdmin(member: Member) = member.role == Role.ADMIN && stores.members.usage().admins == 1
}
