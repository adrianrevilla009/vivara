package io.github.adrianrevilla009.vivara.tenant.application

import io.github.adrianrevilla009.vivara.platform.kernel.Outcome
import io.github.adrianrevilla009.vivara.platform.kernel.context.Actor
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.UuidV7
import io.github.adrianrevilla009.vivara.platform.kernel.time.TimeSource
import io.github.adrianrevilla009.vivara.tenant.domain.EmailAddress
import io.github.adrianrevilla009.vivara.tenant.domain.Invitation
import io.github.adrianrevilla009.vivara.tenant.domain.InvitationStatus
import io.github.adrianrevilla009.vivara.tenant.domain.InvitationToken
import io.github.adrianrevilla009.vivara.tenant.domain.Member
import io.github.adrianrevilla009.vivara.tenant.domain.MemberId
import io.github.adrianrevilla009.vivara.tenant.domain.Refusal
import io.github.adrianrevilla009.vivara.tenant.domain.Tenant
import io.github.adrianrevilla009.vivara.tenant.domain.refused
import java.time.temporal.ChronoUnit

/** Who signed in; [verifiedEmail] is null until they proved that the address is theirs. */
data class Person(
    val id: ActorId,
    val verifiedEmail: EmailAddress?,
    val name: String?,
)

data class Joined(
    val tenant: Tenant,
    val member: Member,
)

/** Turns an invitation into a membership. It takes the link and the invited address. */
class JoinTenant(
    private val work: Work,
    private val stores: Stores,
    private val announce: Announcer,
    private val time: TimeSource,
) {
    private val ids = UuidV7(time)

    fun accept(
        person: Person,
        token: InvitationToken,
    ): Outcome<Refusal, Joined> =
        work.inTenant(token.tenantId) {
            // The lock makes the limit hold when several people accept at once.
            val tenant = stores.tenants.lock(token.tenantId)?.takeIf { it.isActive }
            val invitation = stores.invitations.find(token.invitationId)?.takeIf { it.matches(token) }
            val email = person.verifiedEmail
            when {
                tenant == null || invitation == null -> refused(Refusal.INVITATION_INVALID)
                email == null || email != invitation.email -> refused(Refusal.EMAIL_MISMATCH)
                else -> join(tenant, invitation, person, email)
            }
        }

    private fun join(
        tenant: Tenant,
        invitation: Invitation,
        person: Person,
        email: EmailAddress,
    ): Outcome<Refusal, Joined> {
        val existing = stores.members.ofPerson(tenant.id, person.id)
        return when {
            // A repeated click on the link finds the door already open.
            existing != null && invitation.status == InvitationStatus.ACCEPTED -> {
                Outcome.success(Joined(tenant, existing))
            }

            !invitation.isOpen(time.now()) -> {
                refused(Refusal.INVITATION_INVALID)
            }

            existing != null -> {
                refused(Refusal.ALREADY_MEMBER)
            }

            !stores.hasRoom(tenant, invitation.role) -> {
                refused(Refusal.LIMIT_REACHED)
            }

            else -> {
                val now = time.now().truncatedTo(ChronoUnit.MILLIS)
                val member =
                    Member(MemberId(ids.next()), tenant.id, person.id, email, person.name, invitation.role, now)
                stores.members.add(member)
                stores.invitations.save(invitation.copy(status = InvitationStatus.ACCEPTED))
                announce.member(member, MemberChange.JOINED, Actor.User(person.id), "member.joined")
                Outcome.success(Joined(tenant, member))
            }
        }
    }
}
