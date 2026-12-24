package io.github.adrianrevilla009.vivara.tenant.application

import io.github.adrianrevilla009.vivara.platform.idempotency.IdempotencyKey
import io.github.adrianrevilla009.vivara.platform.kernel.Outcome
import io.github.adrianrevilla009.vivara.platform.kernel.context.Actor
import io.github.adrianrevilla009.vivara.platform.kernel.context.RequestContext
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.kernel.paging.PageSize
import io.github.adrianrevilla009.vivara.platform.testing.time.SteppableTimeSource
import io.github.adrianrevilla009.vivara.tenant.domain.EmailAddress
import io.github.adrianrevilla009.vivara.tenant.domain.Invitation
import io.github.adrianrevilla009.vivara.tenant.domain.InvitationId
import io.github.adrianrevilla009.vivara.tenant.domain.InvitationStatus
import io.github.adrianrevilla009.vivara.tenant.domain.InvitationToken
import io.github.adrianrevilla009.vivara.tenant.domain.Language
import io.github.adrianrevilla009.vivara.tenant.domain.Member
import io.github.adrianrevilla009.vivara.tenant.domain.MemberId
import io.github.adrianrevilla009.vivara.tenant.domain.Plan
import io.github.adrianrevilla009.vivara.tenant.domain.Refusal
import io.github.adrianrevilla009.vivara.tenant.domain.Role
import io.github.adrianrevilla009.vivara.tenant.domain.Tenant
import io.github.adrianrevilla009.vivara.tenant.domain.TenantName
import io.github.adrianrevilla009.vivara.tenant.domain.TenantStatus
import io.github.adrianrevilla009.vivara.tenant.domain.TenantType
import io.github.adrianrevilla009.vivara.tenant.domain.refused
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.util.UUID

/**
 * The use cases on stores in memory. Like the database, they show only what
 * the running transaction may see, and a failure undoes its changes.
 */
class World {
    val time = SteppableTimeSource(Instant.parse("2026-12-22T10:00:00Z"))
    private var tenantRows = mapOf<TenantId, Tenant>()
    private var memberRows = mapOf<MemberId, Member>()
    private var invitationRows = mapOf<InvitationId, Invitation>()
    private val commands = mutableMapOf<Pair<TenantId, IdempotencyKey>, Pair<Any, String>>()
    private var tenantInSight: TenantId? = null
    private var personInSight: ActorId? = null
    private var allInSight = false

    val mails = mutableListOf<InvitationToken>()
    val events = mutableListOf<String>()
    val trail = mutableListOf<String>()
    var mailServerIsUp = true

    private val work =
        object : Work {
            override fun <T : Any> inTenant(
                tenant: TenantId,
                work: () -> T,
            ) = transaction({ tenantInSight = tenant }, work)

            override fun <T : Any> asPerson(
                person: ActorId,
                work: () -> T,
            ) = transaction({ personInSight = person }, work)

            override fun <T : Any> asPersonAlone(
                person: ActorId,
                work: () -> T,
            ) = asPerson(person, work)

            override fun <T : Any> asOperator(
                operator: Actor.Operator,
                work: () -> T,
            ) = transaction({ allInSight = true }, work)
        }

    private fun <T> transaction(
        bind: () -> Unit,
        work: () -> T,
    ): T {
        time.advance(Duration.ofMillis(1)) // so that ids are in order
        val before = Triple(tenantRows, memberRows, invitationRows)
        bind()
        try {
            return work()
        } catch (failure: IllegalStateException) {
            tenantRows = before.first
            memberRows = before.second
            invitationRows = before.third
            throw failure
        } finally {
            tenantInSight = null
            personInSight = null
            allInSight = false
        }
    }

    private val tenants =
        object : Tenants {
            override fun add(tenant: Tenant) = save(tenant)

            override fun save(tenant: Tenant) {
                check(tenant.id == tenantInSight)
                tenantRows = tenantRows + (tenant.id to tenant)
            }

            override fun find(id: TenantId) =
                tenantRows[id]?.takeIf {
                    allInSight || id == tenantInSight ||
                        memberRows.values.any { it.tenantId == id && it.person == personInSight }
                }

            override fun lock(id: TenantId) = find(id)

            override fun newest(
                after: TenantId?,
                limit: PageSize,
            ) = tenantRows.values
                .filter { allInSight && (after == null || "${it.id}" < "$after") }
                .sortedByDescending { "${it.id}" }
                .take(limit.value)
        }

    private val members =
        object : Members {
            private fun visible() =
                memberRows.values.filter {
                    it.tenantId == tenantInSight ||
                        it.person == personInSight
                }

            override fun add(member: Member) = save(member)

            override fun save(member: Member) {
                check(member.tenantId == tenantInSight)
                memberRows = memberRows + (member.id to member)
            }

            override fun remove(id: MemberId) {
                memberRows = memberRows - id
            }

            override fun find(id: MemberId) = visible().find { it.id == id }

            override fun ofPerson(
                tenant: TenantId,
                person: ActorId,
            ) = visible().find { it.tenantId == tenant && it.person == person }

            override fun withEmail(email: EmailAddress) = visible().find { it.email == email }

            override fun allOf(person: ActorId) = visible().filter { it.person == person }

            override fun page(
                after: MemberId?,
                limit: PageSize,
                filter: MemberFilter,
            ) = visible()
                .filter { after == null || "${it.id}" > "$after" }
                .filter { member -> filter.text?.let { "${member.name} ${member.email}".contains(it, true) } ?: true }
                .filter { member -> filter.people?.contains(member.person) ?: true }
                .sortedBy { "${it.id}" }
                .take(limit.value)

            override fun usage() =
                Usage(
                    admins = visible().count { it.role == Role.ADMIN },
                    staff = visible().count { it.role.isStaff },
                    clients = visible().count { !it.role.isStaff },
                )
        }

    private val invitations =
        object : Invitations {
            override fun add(invitation: Invitation) = save(invitation)

            override fun save(invitation: Invitation) {
                check(invitation.tenantId == tenantInSight)
                invitationRows = invitationRows + (invitation.id to invitation)
            }

            override fun find(id: InvitationId) = invitationRows[id]?.takeIf { it.tenantId == tenantInSight }

            private fun pending() =
                invitationRows.values.filter { it.tenantId == tenantInSight && it.status == InvitationStatus.PENDING }

            private fun drop(which: (Invitation) -> Boolean) {
                invitationRows = invitationRows.filterValues { it.tenantId != tenantInSight || !which(it) }
            }

            override fun remove(id: InvitationId) = drop { it.id == id }

            override fun pendingFor(email: EmailAddress) = pending().find { it.email == email }

            override fun pendingBy(inviter: ActorId) = pending().filter { it.invitedBy == inviter }

            override fun open(
                now: Instant,
                after: InvitationId?,
                limit: PageSize,
            ) = pending()
                .filter { it.isOpen(now) && (after == null || "${it.id}" < "$after") }
                .sortedByDescending { "${it.id}" }
                .take(limit.value)

            override fun countOpen(now: Instant) = pending().count { it.isOpen(now) }

            override fun forget(email: EmailAddress) =
                drop { it.email == email && it.status == InvitationStatus.ACCEPTED }

            override fun removeExpired(now: Instant) = drop { it.expiresAt <= now }
        }

    private val log =
        CommandLog { tenant, key, fingerprint, command ->
            when (val earlier = commands[tenant to key]) {
                null -> {
                    command().also { if (it is Outcome.Success) commands[tenant to key] = fingerprint to it.value }
                }

                else -> {
                    if (earlier.first == fingerprint) Outcome.success(earlier.second) else refused(Refusal.KEY_REUSED)
                }
            }
        }

    private val announce =
        Announcer(
            object : TenantEvents {
                override fun created(tenant: Tenant) {
                    events += "created"
                }

                override fun statusChanged(tenant: Tenant) {
                    events += "${tenant.status}"
                }

                override fun entitlementsChanged(tenant: Tenant) {
                    events += "${tenant.plan}"
                }

                override fun memberChanged(
                    member: Member,
                    change: MemberChange,
                ) {
                    events += "$change ${member.role}"
                }
            },
            object : Trail {
                override fun record(
                    tenant: TenantId,
                    actor: Actor,
                    action: String,
                    target: Pair<String, String>,
                    details: Map<String, String>,
                ) {
                    trail += "${actor::class.simpleName} $action" + details["outcome"]?.let { " ($it)" }.orEmpty()
                }

                override fun looked(
                    tenant: TenantId,
                    actor: Actor,
                    action: String,
                    target: Pair<String, String>,
                ) {
                    trail += "${actor::class.simpleName} looked: $action"
                }
            },
        )

    val stores = Stores(tenants, members, invitations)
    private val access = Access(work, stores)
    private val sent = mutableListOf<Pair<EmailAddress, Instant>>()
    private val inviter =
        Inviter(
            invitations,
            { _, _, token ->
                check(mailServerIsUp) { "no mail server" }
                mails += token
            },
            { email, now, limit ->
                val today = sent.filter { (_, at) -> at > now - Duration.ofDays(1) }
                val mayLeave = today.size < limit.toAll && today.count { it.first == email } < limit.toOneAddress
                if (mayLeave) sent += email to now
                mayLeave
            },
            { UUID.randomUUID().toString() },
            announce.trail,
            time,
        )
    val operate = OperateTenants(work, log, stores, inviter, announce, time)
    val billing = FollowBilling(work, stores.tenants, announce)
    val manage = ManageMembers(access, stores, inviter, announce)
    val invite = ManageInvitations(access, stores, log, inviter, time)
    val join = JoinTenant(work, stores, announce, time)

    /** What the next token of a person says. */
    val claims = mutableMapOf<ActorId, Pair<TenantId, Role>>()

    val closed = mutableListOf<ActorId>()

    /** What others do while the identity provider writes. */
    var whileWriting: () -> Unit = {}
    private val accounts =
        object : Accounts {
            override fun activeTenant(person: ActorId) = claims[person]?.first

            override fun activate(
                person: ActorId,
                tenant: Tenant,
                role: Role,
            ) {
                claims[person] = tenant.id to role
                whileWriting()
            }

            override fun deactivate(person: ActorId) {
                claims -= person
            }

            override fun remove(person: ActorId) {
                claims -= person
                closed += person
            }

            override fun activeIn(tenant: TenantId) = claims.filterValues { it.first == tenant }.keys.take(1)
        }
    val erase = EraseMembers(work, stores, inviter, announce, accounts)
    val active = ActiveTenant(work, stores, accounts)

    val operator = Actor.Operator(ActorId.new())

    /** Changes the row as another transaction would. */
    fun suspendUnseen(id: TenantId) {
        tenantRows = tenantRows + (id to tenantRows.getValue(id).copy(status = TenantStatus.SUSPENDED))
    }

    fun createTenant(
        plan: Plan = Plan.STARTER,
        key: String = UUID.randomUUID().toString(),
        name: String = "Gym",
    ): Outcome<Refusal, TenantId> =
        operate.create(
            operator,
            CreateTenant(
                IdempotencyKey(key),
                checkNotNull(TenantName.of(name)),
                TenantType.GYM,
                plan,
                ZoneId.of("Europe/Madrid"),
                Language.SPANISH,
                email("admin@example.com"),
            ),
        )

    /** A tenant whose first admin has joined; returns the admin's context. */
    fun tenantWithAdmin(plan: Plan = Plan.STARTER): RequestContext {
        createTenant(plan)
        return accept("admin@example.com")
    }

    /** Someone signs in with [address] and accepts the last invitation. */
    fun accept(
        address: String,
        person: ActorId = ActorId.new(),
    ): RequestContext {
        val joined = join.accept(person(address, person), mails.last())
        check(joined is Outcome.Success) { "$joined" }
        return RequestContext(joined.value.tenant.id, Actor.User(person))
    }

    /** [admin] invites [address] as [role], who accepts. */
    fun member(
        admin: RequestContext,
        address: String,
        role: Role,
    ): RequestContext {
        check(invite(admin, address, role) is Outcome.Success)
        return accept(address)
    }

    fun invite(
        by: RequestContext,
        address: String,
        role: Role,
        key: String = UUID.randomUUID().toString(),
    ) = invite.invite(by, IdempotencyKey(key), email(address), role)

    fun memberId(of: RequestContext): MemberId = (manage.overview(of) as Outcome.Success).value.me.id

    companion object {
        fun email(text: String) = checkNotNull(EmailAddress.of(text))

        fun person(
            address: String?,
            id: ActorId = ActorId.new(),
        ) = Person(id, address?.let(::email), "Someone")
    }
}
