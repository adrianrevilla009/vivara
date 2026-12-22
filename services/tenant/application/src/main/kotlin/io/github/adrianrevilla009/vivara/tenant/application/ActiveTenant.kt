package io.github.adrianrevilla009.vivara.tenant.application

import io.github.adrianrevilla009.vivara.platform.kernel.Outcome
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.tenant.domain.Refusal
import io.github.adrianrevilla009.vivara.tenant.domain.Role
import io.github.adrianrevilla009.vivara.tenant.domain.Tenant
import io.github.adrianrevilla009.vivara.tenant.domain.refused

data class Membership(
    val tenant: Tenant,
    val role: Role,
)

/**
 * Keeps what tokens say about a person in step with the tables. Work for one
 * person happens one after another, so a removal that commits while the person
 * switches is seen either by the switch or by the event that follows.
 */
class ActiveTenant(
    private val work: Work,
    private val stores: Stores,
    private val accounts: Accounts,
) {
    /** Where the person may go: suspended tenants are left out. */
    fun choices(person: ActorId): List<Membership> =
        work.asPerson(person) {
            stores.members.allOf(person).mapNotNull { member ->
                stores.tenants
                    .find(member.tenantId)
                    ?.takeIf { it.isActive }
                    ?.let { Membership(it, member.role) }
            }
        }

    fun switch(
        person: ActorId,
        to: TenantId,
    ): Outcome<Refusal, Unit> =
        work.asPersonAlone(person) {
            val membership = membership(person, to)
            if (membership != null && activated(person, membership)) {
                Outcome.success(Unit)
            } else {
                refused(Refusal.NOT_ALLOWED)
            }
        }

    /** After a change of the person's membership of [tenant]. */
    fun refresh(
        person: ActorId,
        tenant: TenantId,
    ) = work.asPersonAlone(person) {
        if (accounts.activeTenant(person) == tenant) {
            val membership = membership(person, tenant)
            if (membership == null) accounts.deactivate(person) else activated(person, membership)
        }
    }

    /**
     * Looks again after writing: a suspension that was committed meanwhile has
     * looked for people in the tenant and not found this one.
     */
    private fun activated(
        person: ActorId,
        membership: Membership,
    ): Boolean {
        accounts.activate(person, membership.tenant, membership.role)
        val still = membership(person, membership.tenant.id) != null
        if (!still) accounts.deactivate(person)
        return still
    }

    /** After [tenant] was suspended: everybody who is in it is sent out. */
    fun leave(tenant: TenantId) {
        do {
            val people = accounts.activeIn(tenant)
            people.forEach { refresh(it, tenant) }
            // If it was reactivated meanwhile they stay, and asking again would never end.
        } while (people.isNotEmpty() && people.none { accounts.activeTenant(it) == tenant })
    }

    private fun membership(
        person: ActorId,
        tenant: TenantId,
    ): Membership? {
        val member = stores.members.ofPerson(tenant, person)
        return member?.let { stores.tenants.find(tenant) }?.takeIf { it.isActive }?.let { Membership(it, member.role) }
    }
}
