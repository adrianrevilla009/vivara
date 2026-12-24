package io.github.adrianrevilla009.vivara.tenant.application

import io.github.adrianrevilla009.vivara.platform.kernel.Outcome
import io.github.adrianrevilla009.vivara.platform.kernel.context.Actor
import io.github.adrianrevilla009.vivara.platform.kernel.context.Permission
import io.github.adrianrevilla009.vivara.platform.kernel.context.RequestContext
import io.github.adrianrevilla009.vivara.tenant.domain.Member
import io.github.adrianrevilla009.vivara.tenant.domain.Refusal
import io.github.adrianrevilla009.vivara.tenant.domain.Role
import io.github.adrianrevilla009.vivara.tenant.domain.Tenant
import io.github.adrianrevilla009.vivara.tenant.domain.refused

/** Everything this service stores. */
class Stores(
    val tenants: Tenants,
    val members: Members,
    val invitations: Invitations,
) {
    /** Whether the plan lets one more [role] in; hold the tenant's lock when acting on it. */
    fun hasRoom(
        tenant: Tenant,
        role: Role,
    ): Boolean = tenant.plan.hasRoomFor(role, members.usage().let { if (role.isStaff) it.staff else it.clients })
}

/** Where a change is told: the event for other services, the trail for people. */
class Announcer(
    val events: TenantEvents,
    val trail: Trail,
) {
    fun member(
        member: Member,
        change: MemberChange,
        by: Actor,
        action: String,
    ) {
        events.memberChanged(member, change)
        val details = mapOf("person" to member.person.toString(), "role" to member.role.name)
        trail.record(member.tenantId, by, action, "member" to member.id.toString(), details)
    }
}

/**
 * Decides what members may do. Rights are read from the tables in the
 * transaction that uses them, not from the token, so a removed member is out
 * at once.
 */
class Access(
    private val work: Work,
    private val stores: Stores,
) {
    /** Runs [use] if the tenant is active and the caller is a member with [permission] (null: any member). */
    fun <T : Any> read(
        context: RequestContext,
        permission: Permission?,
        use: (Tenant, Member) -> Outcome<Refusal, T>,
    ): Outcome<Refusal, T> =
        work.inTenant(context.tenantId) {
            check(stores.tenants.find(context.tenantId), context, permission, use)
        }

    /**
     * Like [read], but a program with a key may ask too. What it may do is in its token, because the tenant gave that
     * to the key and not to a member.
     */
    fun <T : Any> readWithKey(
        context: RequestContext,
        permission: Permission,
        use: () -> Outcome<Refusal, T>,
    ): Outcome<Refusal, T> =
        if (context.actor is Actor.Key) {
            work.inTenant(context.tenantId) {
                val isActive = stores.tenants.find(context.tenantId)?.isActive == true
                if (isActive && permission in context.permissions) use() else refused(Refusal.NOT_ALLOWED)
            }
        } else {
            read(context, permission) { _, _ -> use() }
        }

    /** Like [read], for changes: they happen one after another within a tenant. */
    fun <T : Any> change(
        context: RequestContext,
        permission: Permission?,
        use: (Tenant, Member) -> Outcome<Refusal, T>,
    ): Outcome<Refusal, T> =
        work.inTenant(context.tenantId) {
            check(stores.tenants.lock(context.tenantId), context, permission, use)
        }

    private fun <T : Any> check(
        tenant: Tenant?,
        context: RequestContext,
        permission: Permission?,
        use: (Tenant, Member) -> Outcome<Refusal, T>,
    ): Outcome<Refusal, T> {
        val me = (context.actor as? Actor.User)?.let { stores.members.ofPerson(context.tenantId, it.id) }
        return when {
            tenant == null || !tenant.isActive || me == null -> refused(Refusal.NOT_ALLOWED)
            permission != null && permission !in me.role.permissions -> refused(Refusal.NOT_ALLOWED)
            else -> use(tenant, me)
        }
    }
}
