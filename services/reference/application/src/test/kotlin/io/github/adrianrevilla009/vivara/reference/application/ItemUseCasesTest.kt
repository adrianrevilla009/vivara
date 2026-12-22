package io.github.adrianrevilla009.vivara.reference.application

import io.github.adrianrevilla009.vivara.platform.idempotency.IdempotencyKey
import io.github.adrianrevilla009.vivara.platform.idempotency.KeyReused
import io.github.adrianrevilla009.vivara.platform.kernel.Outcome
import io.github.adrianrevilla009.vivara.platform.kernel.context.Actor
import io.github.adrianrevilla009.vivara.platform.kernel.context.RequestContext
import io.github.adrianrevilla009.vivara.platform.kernel.getOrNull
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.kernel.id.UuidV7
import io.github.adrianrevilla009.vivara.platform.kernel.paging.PageSize
import io.github.adrianrevilla009.vivara.platform.testing.time.SteppableTimeSource
import io.github.adrianrevilla009.vivara.reference.domain.ItemId
import io.github.adrianrevilla009.vivara.reference.domain.ItemName
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant

class ItemUseCasesTest {
    private val fakes = Fakes()
    private val time = SteppableTimeSource(Instant.parse("2026-01-01T00:00:00.123456Z"))
    private val register = RegisterItemHandler(fakes, fakes, fakes, fakes.events, UuidV7(time), time)
    private val project = ProjectItemHandler(fakes, fakes.handled, fakes)
    private val queries = ItemQueries(fakes, fakes, fakes)
    private val context = context()

    private fun context() = RequestContext(TenantId.new(), Actor.User(ActorId.new()))

    private fun name(text: String): ItemName = ItemName.of(text).getOrNull().shouldNotBeNull()

    private fun registerItem(
        text: String,
        key: String = "key-for-$text",
        context: RequestContext = this.context,
    ): Outcome<KeyReused, ItemId> {
        time.advance(Duration.ofMillis(1))
        return register.handle(context, RegisterItem(IdempotencyKey(key), name(text)))
    }

    private fun projectAll() = fakes.published.forEach { project.handle(it.itemId.value, it) }

    @Test
    fun `registering stores the item and publishes one event`() {
        val id = registerItem("Mat").getOrNull().shouldNotBeNull()

        val item = queries.find(context, id).shouldNotBeNull()
        item.name.value shouldBe "Mat"
        item.registeredAt shouldBe Instant.parse("2026-01-01T00:00:00.124Z")
        fakes.published shouldContainExactly listOf(item.registered())
    }

    @Test
    fun `a retry returns the same id and publishes nothing new`() {
        registerItem("Mat") shouldBe registerItem("Mat")

        fakes.published shouldHaveSize 1
    }

    @Test
    fun `a key cannot be reused for another name or by another user`() {
        registerItem("Mat", key = "the-same-key")
        val colleague = context.copy(actor = Actor.User(ActorId.new()))

        registerItem("Ball", key = "the-same-key") shouldBe Outcome.failure(KeyReused)
        registerItem("Mat", key = "the-same-key", context = colleague) shouldBe Outcome.failure(KeyReused)
        fakes.stored.values shouldHaveSize 1
    }

    @Test
    fun `another tenant does not find the item`() {
        val id = registerItem("Mat").getOrNull().shouldNotBeNull()
        projectAll()

        queries.find(context(), id) shouldBe null
        queries.newest(context(), null, PageSize.DEFAULT).items shouldHaveSize 0
    }

    @Test
    fun `the list pages newest first until the cursor ends`() {
        listOf("one", "two", "three").forEach(::registerItem)
        projectAll()

        val first = queries.newest(context, null, PageSize(2))
        val second = queries.newest(context, ItemId.parse(first.next.toString()), PageSize(2))

        first.items.map { it.name } shouldContainExactly listOf("three", "two")
        second.items.map { it.name } shouldContainExactly listOf("one")
        second.isLast shouldBe true
    }

    @Test
    fun `a redelivered event does not overwrite the view`() {
        registerItem("Mat")
        val event = fakes.published.single()
        project.handle(event.itemId.value, event)
        project.handle(event.itemId.value, event.copy(name = name("Changed")))

        queries.newest(context, null, PageSize.DEFAULT).items.map { it.name } shouldContainExactly listOf("Mat")
    }
}
