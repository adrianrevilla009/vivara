package io.github.adrianrevilla009.vivara.platform.kernel.context

import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class RequestContextTest {
    private fun describe(actor: Actor): String =
        when (actor) {
            is Actor.User -> "user"
            is Actor.Operator -> "operator"
            is Actor.Service -> "service ${actor.name}"
            is Actor.Key -> "key"
            Actor.System -> "system"
        }

    @Test
    fun `carries the tenant and any kind of actor`() {
        val tenant = TenantId.new()
        val user = Actor.User(ActorId.new())
        RequestContext(tenant, user).tenantId shouldBe tenant
        describe(RequestContext(tenant, user).actor) shouldBe "user"
        describe(Actor.Service(ServiceName("billing"))) shouldBe "service billing"
        describe(Actor.Key(ActorId.new())) shouldBe "key"
        describe(Actor.System) shouldBe "system"
    }

    @Test
    fun `service names are lower-case slugs`() {
        listOf("", "B", "Billing", "billing_service", "-billing").forEach { bad ->
            shouldThrow<IllegalArgumentException> { ServiceName(bad) }
        }
    }
}
