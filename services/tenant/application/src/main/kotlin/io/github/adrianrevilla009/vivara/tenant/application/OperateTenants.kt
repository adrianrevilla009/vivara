package io.github.adrianrevilla009.vivara.tenant.application

import io.github.adrianrevilla009.vivara.platform.idempotency.Fingerprint
import io.github.adrianrevilla009.vivara.platform.idempotency.IdempotencyKey
import io.github.adrianrevilla009.vivara.platform.kernel.Outcome
import io.github.adrianrevilla009.vivara.platform.kernel.context.Actor
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.kernel.id.UuidV7
import io.github.adrianrevilla009.vivara.platform.kernel.map
import io.github.adrianrevilla009.vivara.platform.kernel.paging.Cursor
import io.github.adrianrevilla009.vivara.platform.kernel.paging.Page
import io.github.adrianrevilla009.vivara.platform.kernel.paging.PageSize
import io.github.adrianrevilla009.vivara.platform.kernel.time.TimeSource
import io.github.adrianrevilla009.vivara.tenant.domain.EmailAddress
import io.github.adrianrevilla009.vivara.tenant.domain.InvitationId
import io.github.adrianrevilla009.vivara.tenant.domain.Language
import io.github.adrianrevilla009.vivara.tenant.domain.Plan
import io.github.adrianrevilla009.vivara.tenant.domain.Refusal
import io.github.adrianrevilla009.vivara.tenant.domain.Role
import io.github.adrianrevilla009.vivara.tenant.domain.Tenant
import io.github.adrianrevilla009.vivara.tenant.domain.TenantName
import io.github.adrianrevilla009.vivara.tenant.domain.TenantStatus
import io.github.adrianrevilla009.vivara.tenant.domain.TenantType
import io.github.adrianrevilla009.vivara.tenant.domain.refused
import java.time.ZoneId
import java.time.temporal.ChronoUnit

data class CreateTenant(
    val key: IdempotencyKey,
    val name: TenantName,
    val type: TenantType,
    val plan: Plan,
    val timeZone: ZoneId,
    val language: Language,
    val adminEmail: EmailAddress,
)

/**
 * What platform operators do with tenants. What they list or change is recorded,
 * and so are attempts on unknown tenants.
 */
class OperateTenants(
    private val work: Work,
    private val log: CommandLog,
    private val stores: Stores,
    private val inviter: Inviter,
    private val announce: Announcer,
    private val time: TimeSource,
) {
    private val ids = UuidV7(time)
    private val tenants = stores.tenants

    /**
     * The id is reserved first, in a transaction of its own that belongs to no
     * tenant; the second one creates the tenant unless an earlier attempt did.
     */
    fun create(
        operator: Actor.Operator,
        command: CreateTenant,
    ): Outcome<Refusal, TenantId> {
        val fingerprint =
            with(command) {
                Fingerprint.of(
                    operator,
                    "create-tenant",
                    name.value,
                    type.name,
                    plan.name,
                    timeZone.id,
                    language.name,
                    adminEmail.value,
                )
            }
        val reserved =
            work.inTenant(TenantId.PLATFORM) {
                log.once(TenantId.PLATFORM, command.key, fingerprint) { Outcome.success(ids.next().toString()) }
            }
        return when (reserved) {
            is Outcome.Failure -> reserved
            is Outcome.Success -> createOnce(operator, TenantId.parse(reserved.value), command)
        }
    }

    private fun createOnce(
        operator: Actor.Operator,
        id: TenantId,
        command: CreateTenant,
    ): Outcome<Refusal, TenantId> =
        work.inTenant(id) {
            // The lock makes a retry wait for an attempt that is still under way.
            val existing = tenants.lock(id)
            if (existing != null) {
                record(operator, id, "tenant.created", REPEATED)
                Outcome.success(id)
            } else {
                val tenant =
                    with(command) {
                        val now = time.now().truncatedTo(ChronoUnit.MILLIS)
                        Tenant(id, name, type, plan, timeZone, language, TenantStatus.ACTIVE, now)
                    }
                tenants.add(tenant)
                announce.events.created(tenant)
                record(operator, id, "tenant.created", mapOf("plan" to tenant.plan.name))
                inviter.invite(tenant, command.adminEmail, Role.ADMIN, operator).map { id }
            }
        }

    /** For a first admin who never got the link. Once there is an admin, admins invite. */
    fun inviteAdmin(
        operator: Actor.Operator,
        id: TenantId,
        key: IdempotencyKey,
        email: EmailAddress,
    ): Outcome<Refusal, InvitationId> =
        onExisting(operator, id, "tenant.admin-invited") { tenant ->
            log
                .once(id, key, Fingerprint.of(operator, "invite-admin", email.value)) {
                    if (stores.members.usage().admins > 0) {
                        refused(Refusal.HAS_ADMIN)
                    } else {
                        // Without an admin the only open one is the first, maybe sent to a wrong address.
                        val open = stores.invitations.open(time.now(), after = null, PageSize.DEFAULT)
                        open.forEach { inviter.revoke(it, operator) }
                        inviter.invite(tenant, email, Role.ADMIN, operator).map { "$it" }
                    }
                }.map(InvitationId::parse)
        }

    fun list(
        operator: Actor.Operator,
        after: TenantId?,
        size: PageSize,
    ): Page<Tenant> =
        work.asOperator(operator) {
            val found = tenants.newest(after, size)
            announce.trail.looked(TenantId.PLATFORM, operator, "tenant.listed", "platform" to "tenants")
            Page(found, found.lastOrNull()?.takeIf { found.size == size.value }?.let { Cursor(it.id.toString()) })
        }

    fun changeStatus(
        operator: Actor.Operator,
        id: TenantId,
        status: TenantStatus,
    ): Outcome<Refusal, Unit> {
        val action = if (status == TenantStatus.ACTIVE) "tenant.reactivated" else "tenant.suspended"
        return onExisting(operator, id, action) { tenant ->
            val changed = tenant.copy(status = status)
            if (changed != tenant) {
                tenants.save(changed)
                announce.events.statusChanged(changed)
            }
            record(operator, id, action, if (changed == tenant) REPEATED else emptyMap())
            Outcome.success(Unit)
        }
    }

    /** People above a lower plan's limits stay; nobody joins until there is room. */
    fun changePlan(
        operator: Actor.Operator,
        id: TenantId,
        plan: Plan,
    ): Outcome<Refusal, Unit> =
        onExisting(operator, id, "tenant.plan-changed") { tenant ->
            val changed = tenant.copy(plan = plan)
            if (changed != tenant) {
                tenants.save(changed)
                announce.events.entitlementsChanged(changed)
            }
            val repeated = if (changed == tenant) REPEATED else emptyMap()
            record(operator, id, "tenant.plan-changed", mapOf("plan" to plan.name) + repeated)
            Outcome.success(Unit)
        }

    /** An attempt on an unknown tenant is recorded too, for the platform. */
    private fun <T : Any> onExisting(
        operator: Actor.Operator,
        id: TenantId,
        action: String,
        use: (Tenant) -> Outcome<Refusal, T>,
    ): Outcome<Refusal, T> {
        val answer = work.inTenant(id) { tenants.lock(id)?.let(use) ?: refused(Refusal.NOT_FOUND) }
        if (answer == refused(Refusal.NOT_FOUND)) {
            work.inTenant(TenantId.PLATFORM) {
                val details = mapOf("outcome" to "not-found")
                announce.trail.record(TenantId.PLATFORM, operator, action, "tenant" to "$id", details)
            }
        }
        return answer
    }

    private fun record(
        operator: Actor.Operator,
        id: TenantId,
        action: String,
        details: Map<String, String>,
    ) = announce.trail.record(id, operator, action, "tenant" to "$id", details)

    private companion object {
        val REPEATED = mapOf("outcome" to "unchanged")
    }
}
