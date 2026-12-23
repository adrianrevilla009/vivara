package io.github.adrianrevilla009.vivara.tenant.application

import io.github.adrianrevilla009.vivara.platform.idempotency.IdempotencyKey
import io.github.adrianrevilla009.vivara.platform.kernel.Outcome
import io.github.adrianrevilla009.vivara.platform.kernel.getOrNull
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.kernel.paging.PageSize
import io.github.adrianrevilla009.vivara.tenant.domain.Plan
import io.github.adrianrevilla009.vivara.tenant.domain.Refusal
import io.github.adrianrevilla009.vivara.tenant.domain.Role
import io.github.adrianrevilla009.vivara.tenant.domain.TenantStatus
import io.github.adrianrevilla009.vivara.tenant.domain.refused
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.time.Instant

class OperateTenantsTest {
    private val world = World()
    private val operator = world.operator

    private fun listed(
        after: TenantId? = null,
        size: Int = 10,
    ) = world.operate.list(operator, after, PageSize(size))

    @Test
    fun `creating a tenant announces it, records it and invites its first admin`() {
        val id = world.createTenant().getOrNull().shouldNotBeNull()

        val tenant = listed().items.single()
        tenant.id shouldBe id
        tenant.status shouldBe TenantStatus.ACTIVE
        world.events shouldContainExactly listOf("created")
        world.trail.take(2) shouldContainExactly listOf("Operator tenant.created", "Operator invitation.sent")
        world.mails.single().tenantId shouldBe id

        val admin = world.accept("admin@example.com")
        world.manage
            .overview(admin)
            .getOrNull()
            ?.me
            ?.role shouldBe Role.ADMIN
    }

    @Test
    fun `a retry creates nothing new, another request with the same key is refused`() {
        val first = world.createTenant(key = "the-same-key")

        world.createTenant(key = "the-same-key") shouldBe first
        world.createTenant(key = "the-same-key", name = "Other") shouldBe refused(Refusal.KEY_REUSED)
        listed().items shouldHaveSize 1
        world.mails shouldHaveSize 1
    }

    @Test
    fun `without a mail server nothing is created, and a retry completes the work`() {
        world.mailServerIsUp = false
        shouldThrow<IllegalStateException> { world.createTenant(key = "the-same-key") }
        listed().items.shouldBeEmpty()

        world.mailServerIsUp = true
        world.createTenant(key = "the-same-key").getOrNull() shouldBe listed().items.single().id
        world.mails shouldHaveSize 1
    }

    @Test
    fun `the list goes page by page from new to old, and looking is recorded`() {
        val ids = List(3) { world.createTenant().getOrNull() }

        val first = listed(size = 2)
        first.items.map { it.id } shouldContainExactly listOf(ids[2], ids[1])
        val second = listed(after = first.next?.let { TenantId.parse(it.value) }, size = 2)
        second.items.map { it.id } shouldContainExactly listOf(ids[0])
        second.next shouldBe null
        world.trail.last() shouldBe "Operator looked: tenant.listed"
    }

    @Test
    fun `a suspended tenant is closed to its members until it is reactivated`() {
        val admin = world.tenantWithAdmin()

        world.operate.changeStatus(operator, admin.tenantId, TenantStatus.SUSPENDED)
        world.manage.overview(admin) shouldBe refused(Refusal.NOT_ALLOWED)
        world.invite(admin, "ana@example.com", Role.CLIENT) shouldBe refused(Refusal.NOT_ALLOWED)

        world.operate.changeStatus(operator, admin.tenantId, TenantStatus.ACTIVE)
        world.manage
            .overview(admin)
            .getOrNull()
            .shouldNotBeNull()
        world.events.takeLast(2) shouldContainExactly listOf("SUSPENDED", "ACTIVE")
        world.trail.takeLast(2) shouldContainExactly listOf("Operator tenant.suspended", "Operator tenant.reactivated")
    }

    @Test
    fun `a tenant gets the plan it pays for, once`() {
        val id = world.createTenant().getOrNull().shouldNotBeNull()

        val now = Instant.parse("2026-06-01T10:00:00Z")

        repeat(2) { world.billing.planPaid(id, Plan.UNLIMITED, now) }
        // Heard of late: it was in force before.
        world.billing.planPaid(id, Plan.GROWTH, now.minusMillis(1))
        world.billing.planPaid(TenantId.new(), Plan.GROWTH, now)

        world.events shouldContainExactly listOf("created", "UNLIMITED")
        world.trail.count { "plan-changed" in it } shouldBe 1
        listed().items.single().plan shouldBe Plan.UNLIMITED

        world.billing.planPaid(id, Plan.STARTER, now.plusSeconds(1))
        world.events.last() shouldBe "STARTER"
    }

    @Test
    fun `a new plan is announced once, and an unknown tenant is not found`() {
        val id = world.createTenant().getOrNull().shouldNotBeNull()

        repeat(2) { world.operate.changePlan(operator, id, Plan.GROWTH) shouldBe Outcome.success(Unit) }

        world.events shouldContainExactly listOf("created", "GROWTH")
        world.trail.takeLast(2) shouldContainExactly
            listOf("Operator tenant.plan-changed", "Operator tenant.plan-changed (unchanged)")
        listed().items.single().plan shouldBe Plan.GROWTH
        world.operate.changePlan(operator, TenantId.new(), Plan.GROWTH) shouldBe refused(Refusal.NOT_FOUND)
        world.trail.last() shouldBe "Operator tenant.plan-changed (not-found)"
    }

    @Test
    fun `a tenant whose first admin never came gets another invitation, until it has an admin`() {
        val id = world.createTenant().getOrNull().shouldNotBeNull()
        val lost = world.mails.last()

        fun again(key: String) =
            world.operate.inviteAdmin(operator, id, IdempotencyKey(key), World.email("right@example.com"))

        val invited = again("first-try")
        again("first-try") shouldBe invited
        world.mails shouldHaveSize 2
        world.join.accept(World.person("admin@example.com"), lost) shouldBe refused(Refusal.INVITATION_INVALID)

        val admin = world.accept("right@example.com")
        world.manage
            .overview(admin)
            .getOrNull()
            ?.me
            ?.role shouldBe Role.ADMIN
        again("second-try") shouldBe refused(Refusal.HAS_ADMIN)
        val nowhere =
            world.operate.inviteAdmin(
                operator,
                TenantId.new(),
                IdempotencyKey("third-try"),
                World.email("a@b.test"),
            )
        nowhere shouldBe refused(Refusal.NOT_FOUND)
    }
}
