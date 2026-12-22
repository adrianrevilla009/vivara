package io.github.adrianrevilla009.vivara.tenant.application

import io.github.adrianrevilla009.vivara.platform.kernel.Outcome
import io.github.adrianrevilla009.vivara.platform.kernel.context.Actor
import io.github.adrianrevilla009.vivara.platform.kernel.context.RequestContext
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.tenant.domain.Plan
import io.github.adrianrevilla009.vivara.tenant.domain.Refusal
import io.github.adrianrevilla009.vivara.tenant.domain.Role
import io.github.adrianrevilla009.vivara.tenant.domain.TenantStatus
import io.github.adrianrevilla009.vivara.tenant.domain.refused
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class ActiveTenantTest {
    private val world = World()
    private val north = world.tenantWithAdmin(Plan.GROWTH)
    private val south = world.tenantWithAdmin(Plan.GROWTH)
    private val ana = ActorId.new()

    private fun join(
        admin: RequestContext,
        role: Role,
    ): RequestContext {
        world.invite(admin, "ana@example.com", role)
        return world.accept("ana@example.com", ana)
    }

    private fun suspend(tenant: TenantId) =
        world.operate.changeStatus(world.operator, tenant, TenantStatus.SUSPENDED) shouldBe Outcome.success(Unit)

    @Test
    fun `one login works in several tenants, with the role it has in each`() {
        join(north, Role.COACH)
        join(south, Role.CLIENT)
        world.active.choices(ana).map { it.tenant.id to it.role } shouldContainExactlyInAnyOrder
            listOf(north.tenantId to Role.COACH, south.tenantId to Role.CLIENT)

        world.active.switch(ana, north.tenantId) shouldBe Outcome.success(Unit)
        world.claims[ana] shouldBe (north.tenantId to Role.COACH)
        world.active.switch(ana, south.tenantId) shouldBe Outcome.success(Unit)
        world.claims[ana] shouldBe (south.tenantId to Role.CLIENT)
    }

    @Test
    fun `nobody switches to a tenant that is suspended or not theirs`() {
        join(north, Role.COACH)
        suspend(north.tenantId)

        listOf(north.tenantId, south.tenantId, TenantId.new()).forEach {
            world.active.switch(ana, it) shouldBe refused(Refusal.NOT_ALLOWED)
        }
        world.active.choices(ana) shouldBe emptyList()
        world.claims shouldBe emptyMap()
    }

    @Test
    fun `a suspension in the middle of a switch wins`() {
        join(north, Role.COACH)
        // It has looked for people in the tenant before this one arrived.
        world.whileWriting = { world.suspendUnseen(north.tenantId) }

        world.active.switch(ana, north.tenantId) shouldBe refused(Refusal.NOT_ALLOWED)
        world.claims[ana] shouldBe null
    }

    @Test
    fun `tokens follow a changed role and a removal`() {
        val member = world.memberId(join(north, Role.COACH))
        world.active.switch(ana, north.tenantId)

        world.manage.changeRole(north, member, Role.CLIENT)
        world.active.refresh(ana, north.tenantId)
        world.claims[ana] shouldBe (north.tenantId to Role.CLIENT)

        world.manage.remove(north, member)
        world.active.refresh(ana, north.tenantId)
        world.claims[ana] shouldBe null
    }

    @Test
    fun `a change in one tenant leaves a person alone who works in another`() {
        join(north, Role.COACH)
        join(south, Role.CLIENT)
        world.active.switch(ana, south.tenantId)

        world.active.refresh(ana, north.tenantId)
        world.claims[ana] shouldBe (south.tenantId to Role.CLIENT)
    }

    @Test
    fun `a suspension sends everybody out, unless it is over by then`() {
        val people = listOf(join(north, Role.COACH), north).map { (it.actor as Actor.User).id }
        people.forEach { world.active.switch(it, north.tenantId) }
        val other = (south.actor as Actor.User).id
        world.active.switch(other, south.tenantId)

        world.active.leave(north.tenantId)
        world.claims.keys.toList() shouldContainExactly people + other

        suspend(north.tenantId)
        world.active.leave(north.tenantId)
        world.claims.keys.toList() shouldContainExactly listOf(other)
    }
}
