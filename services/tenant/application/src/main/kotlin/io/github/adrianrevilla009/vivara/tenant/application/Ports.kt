package io.github.adrianrevilla009.vivara.tenant.application

import io.github.adrianrevilla009.vivara.platform.idempotency.Fingerprint
import io.github.adrianrevilla009.vivara.platform.idempotency.IdempotencyKey
import io.github.adrianrevilla009.vivara.platform.kernel.Outcome
import io.github.adrianrevilla009.vivara.platform.kernel.context.Actor
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.kernel.paging.PageSize
import io.github.adrianrevilla009.vivara.tenant.domain.EmailAddress
import io.github.adrianrevilla009.vivara.tenant.domain.Invitation
import io.github.adrianrevilla009.vivara.tenant.domain.InvitationId
import io.github.adrianrevilla009.vivara.tenant.domain.InvitationToken
import io.github.adrianrevilla009.vivara.tenant.domain.Member
import io.github.adrianrevilla009.vivara.tenant.domain.MemberId
import io.github.adrianrevilla009.vivara.tenant.domain.Refusal
import io.github.adrianrevilla009.vivara.tenant.domain.Role
import io.github.adrianrevilla009.vivara.tenant.domain.Tenant
import java.time.Instant

/** Runs work in one transaction; what it sees is decided by whom it runs for. */
interface Work {
    fun <T : Any> inTenant(
        tenant: TenantId,
        work: () -> T,
    ): T

    /** Sees the person's own memberships and the tenants they belong to. */
    fun <T : Any> asPerson(
        person: ActorId,
        work: () -> T,
    ): T

    /** Like [asPerson], and makes other such work for the same person wait until this is done. */
    fun <T : Any> asPersonAlone(
        person: ActorId,
        work: () -> T,
    ): T

    /** Sees every tenant, but none of their people. */
    fun <T : Any> asOperator(
        operator: Actor.Operator,
        work: () -> T,
    ): T
}

/**
 * The accounts people sign in with. The active tenant is stored there, because
 * their tokens are made of it. Throws when the identity provider is down.
 */
interface Accounts {
    fun activeTenant(person: ActorId): TenantId?

    /** Tokens issued from now on name [tenant] and what [role] may do. */
    fun activate(
        person: ActorId,
        tenant: Tenant,
        role: Role,
    )

    /** Tokens issued from now on name no tenant. */
    fun deactivate(person: ActorId)

    /** The account and its sessions go; nobody signs in with it again. The same when it is gone already. */
    fun remove(person: ActorId)

    /** Some of the people whose active tenant is [tenant]; empty when there are none. */
    fun activeIn(tenant: TenantId): List<ActorId>
}

/** Runs a command once per key and forgets refusals; call it inside [Work]. */
fun interface CommandLog {
    fun once(
        tenant: TenantId,
        key: IdempotencyKey,
        fingerprint: Fingerprint,
        command: () -> Outcome<Refusal, String>,
    ): Outcome<Refusal, String>
}

interface Tenants {
    fun add(tenant: Tenant)

    fun save(tenant: Tenant)

    fun find(id: TenantId): Tenant?

    /**
     * Like [find], and makes other changes to the tenant, its members and even
     * its creation wait until this one is done.
     */
    fun lock(id: TenantId): Tenant?

    /** Newest first, starting below [after]. */
    fun newest(
        after: TenantId?,
        limit: PageSize,
    ): List<Tenant>
}

interface Members {
    fun add(member: Member)

    fun save(member: Member)

    fun remove(id: MemberId)

    fun find(id: MemberId): Member?

    fun ofPerson(
        tenant: TenantId,
        person: ActorId,
    ): Member?

    fun withEmail(email: EmailAddress): Member?

    /** All visible memberships of one person. */
    fun allOf(person: ActorId): List<Member>

    /** Oldest first, starting above [after]. */
    fun page(
        after: MemberId?,
        limit: PageSize,
        filter: MemberFilter = MemberFilter(),
    ): List<Member>

    fun usage(): Usage
}

/** Members with [text] in their name or address, among [people]; null means any. */
data class MemberFilter(
    val text: String? = null,
    val people: Set<ActorId>? = null,
) {
    init {
        require(text == null || text.length in 1..MAX_TEXT)
        require(people == null || people.size in 1..MAX_PEOPLE)
    }

    companion object {
        const val MAX_TEXT = 100
        const val MAX_PEOPLE = 100
    }
}

/** How many people of each kind are members. */
data class Usage(
    val admins: Int,
    val staff: Int,
    val clients: Int,
)

interface Invitations {
    fun add(invitation: Invitation)

    fun save(invitation: Invitation)

    fun remove(id: InvitationId)

    fun find(id: InvitationId): Invitation?

    fun pendingFor(email: EmailAddress): Invitation?

    fun pendingBy(inviter: ActorId): List<Invitation>

    /** Pending and not expired at [now]; newest first, starting below [after]. */
    fun open(
        now: Instant,
        after: InvitationId?,
        limit: PageSize,
    ): List<Invitation>

    fun countOpen(now: Instant): Int

    /** Forgets accepted invitations of an address that is no longer a member's. */
    fun forget(email: EmailAddress)

    fun removeExpired(now: Instant)
}

/** Remembers for a day which mails left, by a fingerprint of their address. */
fun interface SentMails {
    /** Notes one more to [email], unless this tenant has sent [limit] or more in the day before [now]. */
    fun mayLeave(
        email: EmailAddress,
        now: Instant,
        limit: MailLimit,
    ): Boolean
}

data class MailLimit(
    val toOneAddress: Int,
    val toAll: Int,
)

/** Delivers the link. Throws when the mail server does not take it. */
fun interface InvitationMail {
    fun send(
        invitation: Invitation,
        tenant: Tenant,
        token: InvitationToken,
    )
}

fun interface Secrets {
    fun next(): String
}

/** Facts for the rest of the system. */
interface TenantEvents {
    fun created(tenant: Tenant)

    fun statusChanged(tenant: Tenant)

    fun entitlementsChanged(tenant: Tenant)

    fun memberChanged(
        member: Member,
        change: MemberChange,
    )
}

enum class MemberChange { JOINED, ROLE_CHANGED, REMOVED }

/** Writes who did what; call it inside [Work]. */
interface Trail {
    fun record(
        tenant: TenantId,
        actor: Actor,
        action: String,
        target: Pair<String, String>,
        details: Map<String, String>,
    )

    /** Someone read what is not theirs. */
    fun looked(
        tenant: TenantId,
        actor: Actor,
        action: String,
        target: Pair<String, String>,
    )
}
