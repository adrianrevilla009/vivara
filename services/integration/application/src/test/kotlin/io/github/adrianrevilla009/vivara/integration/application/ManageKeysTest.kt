package io.github.adrianrevilla009.vivara.integration.application

import io.github.adrianrevilla009.vivara.integration.domain.ApiKeyId
import io.github.adrianrevilla009.vivara.integration.domain.Grant
import io.github.adrianrevilla009.vivara.integration.domain.KeyName
import io.github.adrianrevilla009.vivara.platform.idempotency.IdempotencyKey
import io.github.adrianrevilla009.vivara.platform.kernel.Outcome
import io.github.adrianrevilla009.vivara.platform.kernel.context.RequestContext
import io.github.adrianrevilla009.vivara.platform.kernel.getOrNull
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.util.UUID

class ManageKeysTest {
    private val office = Office()

    private fun create(
        attempt: String,
        name: String = "Website",
        context: RequestContext = office.administrator,
    ) = office.manageKeys.create(
        context,
        IdempotencyKey("attempt-$attempt"),
        KeyName(name),
        setOf(Grant.CLASSES_MANAGE, Grant.MEMBERS_READ),
    )

    @Test
    fun `a key is made once, and the same request again gives the same secret`() {
        val key = checkNotNull(create("1").getOrNull())
        val again = checkNotNull(create("1").getOrNull())
        listOf(again.id, again.secret) shouldBe listOf(key.id, key.secret)

        val shown = office.manageKeys.all(office.administrator).getOrNull()
        checkNotNull(shown).single().id shouldBe key.id
        office.trail.single() shouldBe
            "api-key.created ${key.id} {name=Website, permissions=classes:manage, members:read}"
        create("1", name = "Other") shouldBe Outcome.failure(Refusal.KEY_REUSED)
    }

    @Test
    fun `while Keycloak is away the key waits for the next try`() {
        office.isKeycloakUp = false
        shouldThrow<IllegalStateException> { create("1") }
        office.isKeycloakUp = true
        val key = checkNotNull(create("1").getOrNull())
        office.accounts shouldBe mapOf(key.id to true)
        office.keys shouldHaveSize 1
    }

    @Test
    fun `an ended key is gone, but stays while Keycloak still knows it`() {
        val key = checkNotNull(create("1").getOrNull())
        office.isKeycloakUp = false
        shouldThrow<IllegalStateException> { office.manageKeys.end(office.administrator, key.id) }
        office.keys shouldHaveSize 1

        office.isKeycloakUp = true
        office.manageKeys.end(office.administrator, key.id) shouldBe Outcome.success(Unit)
        office.keys.shouldBeEmpty()
        office.accounts shouldBe emptyMap()
        office.trail.last() shouldBe "api-key.ended ${key.id} {}"
        office.manageKeys.end(office.administrator, key.id) shouldBe Outcome.failure(Refusal.NOT_FOUND)
        create("1") shouldBe Outcome.failure(Refusal.NOT_FOUND)
    }

    @Test
    fun `a tenant has ten keys at most, and only administrators make them`() {
        repeat(10) { create("$it").getOrNull()?.id shouldBe office.keys.last().id }
        create("10") shouldBe Outcome.failure(Refusal.TOO_MANY)

        create("11", context = office.trainer) shouldBe Outcome.failure(Refusal.NOT_ALLOWED)
        office.manageKeys.all(office.trainer) shouldBe Outcome.failure(Refusal.NOT_ALLOWED)
        office.manageKeys.end(office.trainer, ApiKeyId(UUID.randomUUID())) shouldBe
            Outcome.failure(Refusal.NOT_ALLOWED)
    }

    @Test
    fun `a key that is ended, or whose tenant is suspended, while it is made opens nothing`() {
        office.whileOpening = {
            office.whileOpening = {}
            office.manageKeys.end(office.administrator, office.keys.single().id)
        }
        create("1") shouldBe Outcome.failure(Refusal.NOT_FOUND)
        office.accounts shouldBe emptyMap()

        office.whileOpening = { office.manageKeys.follow(office.tenant, isActive = false) }
        create("2") shouldBe Outcome.failure(Refusal.NOT_ALLOWED)
        office.accounts.values.toList() shouldBe listOf(false)
    }

    @Test
    fun `keys rest while their tenant is suspended`() {
        val key = checkNotNull(create("1").getOrNull())
        office.manageKeys.follow(office.tenant, isActive = false)
        office.accounts shouldBe mapOf(key.id to false)
        office.manageKeys.follow(office.tenant, isActive = true)
        office.accounts shouldBe mapOf(key.id to true)
        office.manageKeys.follow(office.tenant, isActive = false)
        create("2") shouldBe Outcome.failure(Refusal.NOT_ALLOWED)
        office.keys shouldHaveSize 1
        key.id.clientId() shouldBe "vivara-key-${key.id}"
    }
}
