package io.github.adrianrevilla009.vivara.integration.application

import io.github.adrianrevilla009.vivara.integration.domain.Address
import io.github.adrianrevilla009.vivara.integration.domain.DeliveryId
import io.github.adrianrevilla009.vivara.integration.domain.DeliveryState
import io.github.adrianrevilla009.vivara.integration.domain.News
import io.github.adrianrevilla009.vivara.integration.domain.Topic
import io.github.adrianrevilla009.vivara.integration.domain.WebhookId
import io.github.adrianrevilla009.vivara.platform.idempotency.IdempotencyKey
import io.github.adrianrevilla009.vivara.platform.kernel.Outcome
import io.github.adrianrevilla009.vivara.platform.kernel.getOrNull
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import java.time.Duration
import java.util.UUID
import java.util.concurrent.Executors

class WebhooksTest {
    private val office = Office()
    private val manage = office.manageWebhooks

    /** One thread, so that the fakes need no locks. */
    private val threads = Executors.newSingleThreadExecutor()

    @AfterEach
    fun stop() = threads.shutdown()

    private fun add(
        attempt: String,
        address: String = "https://example.com/$attempt",
        vararg topics: Topic = arrayOf(Topic.MEMBER),
    ) = manage.add(
        office.administrator,
        IdempotencyKey("attempt-$attempt"),
        Address.parse(address),
        topics.toSet(),
    )

    private fun added(
        attempt: String,
        vararg topics: Topic = arrayOf(Topic.MEMBER),
    ) = checkNotNull(add(attempt, topics = topics).getOrNull())

    private fun hear(topic: Topic = Topic.MEMBER) =
        News(UUID.randomUUID(), topic, """{"a":1}""", emptySet()).also { office.tellNews.hear(office.tenant, it) }

    private fun send() = office.tellNews.sendDue(threads)

    private fun states() = office.deliveries.values.map { it.state }

    @Test
    fun `a webhook is added once and says its secret once more only to the same request`() {
        val new = added("1")
        added("1").secret shouldBe new.secret
        checkNotNull(manage.all(office.administrator).getOrNull()).map { it.id } shouldContainExactly listOf(new.id)
        office.trail shouldContainExactly
            listOf("webhook.added ${new.id} {host=example.com, topics=member.changed}")

        add("1", "https://example.com/other") shouldBe Outcome.failure(Refusal.KEY_REUSED)
        add("2", "http://example.com") shouldBe Outcome.failure(Refusal.NOT_SECURE)
        (2..5).forEach { added("$it") }
        add("6") shouldBe Outcome.failure(Refusal.TOO_MANY)

        manage.remove(office.administrator, new.id) shouldBe Outcome.success(Unit)
        manage.remove(office.administrator, new.id) shouldBe Outcome.failure(Refusal.NOT_FOUND)
        add("1") shouldBe Outcome.failure(Refusal.NOT_FOUND)
    }

    @Test
    fun `whoever may not manage integrations sees and changes nothing`() {
        val id = added("1").id
        val refused = Outcome.failure(Refusal.NOT_ALLOWED)
        manage.all(office.trainer) shouldBe refused
        manage.add(
            office.trainer,
            IdempotencyKey("attempt-2"),
            Address.parse("https://a.com"),
            setOf(Topic.MEMBER),
        ) shouldBe
            refused
        manage.remove(office.trainer, id) shouldBe refused
        manage.switchOn(office.trainer, id) shouldBe refused
        manage.deliveries(office.trainer, id) shouldBe refused
        manage.sendAgain(office.trainer, DeliveryId(UUID.randomUUID())) shouldBe refused
    }

    @Test
    fun `an event is told once to each webhook that wants it, signed`() {
        val members = added("1")
        val both = added("2", Topic.MEMBER, Topic.BOOKING)
        val news = hear()
        office.tellNews.hear(office.tenant, news)
        val booking = hear(Topic.BOOKING)
        send() shouldBe false

        office.calls.map { (webhook, headers) -> webhook.id to headers["webhook-id"] } shouldContainExactly
            listOf(members.id to "${news.event}", both.id to "${news.event}", both.id to "${booking.event}")
        val (_, headers, body) = office.calls.first()
        body shouldBe news.body
        headers["webhook-timestamp"] shouldBe "${office.now.epochSecond}"
        headers["webhook-signature"] shouldBe members.secret.sign("${news.event}", office.now, news.body)
        states().distinct() shouldContainExactly listOf(DeliveryState.ARRIVED)
        office.counted shouldBe List(3) { "arrived" }

        send()
        office.calls shouldHaveSize 3
    }

    @Test
    fun `a failure is tried again later, and holds back what comes after it only for that webhook`() {
        val broken = added("1")
        val fine = added("2")
        office.answer = { if (it.id == broken.id) Answer(false, "HTTP 500") else Answer(true, "HTTP 200") }
        hear()
        hear()
        send()
        office.calls.count { it.first.id == broken.id } shouldBe 1
        office.calls.count { it.first.id == fine.id } shouldBe 2
        office.hooks.getValue(broken.id).failingSince shouldBe office.now

        office.answer = { Answer(true, "HTTP 200") }
        office.pass(Duration.ofMinutes(1))
        send()
        states().distinct() shouldContainExactly listOf(DeliveryState.ARRIVED)
        office.hooks.getValue(broken.id).failingSince shouldBe null
        val shown = checkNotNull(manage.deliveries(office.administrator, broken.id).getOrNull())
        shown.map { it.attempts }.sorted() shouldContainExactly listOf(1, 2)
        manage.deliveries(office.administrator, WebhookId(UUID.randomUUID())) shouldBe
            Outcome.failure(Refusal.NOT_FOUND)
    }

    @Test
    fun `a webhook that fails for days is switched off until somebody switches it on`() {
        val id = added("1").id
        office.answer = { Answer(false, "no connection") }
        hear()
        send()
        office.pass(Duration.ofDays(3))
        send()
        office.hooks.getValue(id).isOff shouldBe true
        hear()
        office.deliveries.keys shouldHaveSize 1

        send()
        office.calls shouldHaveSize 2
        manage.sendAgain(office.administrator, office.deliveries.keys.single()) shouldBe
            Outcome.failure(Refusal.IS_OFF)
        // What waits leaves at once, whenever its next attempt would have been.
        manage.switchOn(office.administrator, id) shouldBe Outcome.success(Unit)
        office.answer = { Answer(true, "HTTP 200") }
        send()
        states() shouldContainExactly listOf(DeliveryState.ARRIVED)
        manage.switchOn(office.administrator, WebhookId(UUID.randomUUID())) shouldBe Outcome.failure(Refusal.NOT_FOUND)
    }

    @Test
    fun `a delivery is sent again on demand, one that waits at once`() {
        added("1")
        office.answer = { Answer(false, "HTTP 500") }
        hear()
        send()
        val id = office.deliveries.keys.single()
        manage.sendAgain(office.administrator, id) shouldBe Outcome.success(Unit)
        office.answer = { Answer(true, "HTTP 200") }
        send()
        office.deliveries.getValue(id).attempts shouldBe 2
        manage.sendAgain(office.administrator, id) shouldBe Outcome.success(Unit)
        send()
        office.calls shouldHaveSize 3
        manage.sendAgain(office.administrator, DeliveryId(UUID.randomUUID())) shouldBe
            Outcome.failure(Refusal.NOT_FOUND)
    }

    @Test
    fun `a slow webhook ends its round early`() {
        added("1")
        repeat(3) { hear() }
        office.answer = {
            office.pass(TellNews.ROUND)
            Answer(true, "HTTP 200")
        }
        send()
        office.calls shouldHaveSize 1
        repeat(2) { send() }
        office.calls shouldHaveSize 3
    }

    @Test
    fun `what was removed during the call stays removed`() {
        val id = added("1").id
        hear()
        office.answer = {
            manage.remove(office.administrator, id)
            Answer(false, "HTTP 500")
        }
        send()
        office.deliveries.values.shouldBeEmpty()
        office.hooks.values.shouldBeEmpty()
    }

    @Test
    fun `many deliveries leave in several rounds, and old ones are forgotten`() {
        (1..5).forEach { added("$it") }
        repeat(25) { hear() }
        send()
        office.calls shouldHaveSize 5 * TellNews.EACH
        repeat(4) { send() }
        office.calls shouldHaveSize 5 * 25
        states().distinct() shouldContainExactly listOf(DeliveryState.ARRIVED)

        office.pass(TellNews.KEEP)
        hear()
        office.pass(Duration.ofSeconds(1))
        office.tellNews.forgetOld()
        office.deliveries.values
            .map { it.state }
            .distinct() shouldContainExactly listOf(DeliveryState.PENDING)
    }
}
