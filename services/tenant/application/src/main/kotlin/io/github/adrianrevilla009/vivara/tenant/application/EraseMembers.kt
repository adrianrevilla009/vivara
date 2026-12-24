package io.github.adrianrevilla009.vivara.tenant.application

import io.github.adrianrevilla009.vivara.platform.kernel.context.Actor
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId

/** Somebody deletes their account: the login goes first, so that they cannot come back meanwhile. */
class EraseMembers(
    private val work: Work,
    private val stores: Stores,
    private val inviter: Inviter,
    private val announce: Announcer,
    private val accounts: Accounts,
) {
    fun closeAccount(person: ActorId) = accounts.remove(person)

    /** Also when they are the last administrator: a tenant can be without one, a person has a right to go. */
    fun leave(
        tenant: TenantId,
        person: ActorId,
    ) {
        work.inTenant(tenant) {
            stores.tenants.lock(tenant)
            stores.members.ofPerson(tenant, person)?.let { member ->
                stores.members.remove(member.id)
                stores.invitations.forget(member.email)
                inviter.revokeBeyond(emptySet(), person, Actor.System)
                announce.member(member, MemberChange.REMOVED, Actor.System, "member.erased")
            }
            Unit
        }
    }
}
