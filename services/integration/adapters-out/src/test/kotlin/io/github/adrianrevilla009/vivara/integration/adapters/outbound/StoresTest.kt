package io.github.adrianrevilla009.vivara.integration.adapters.outbound

import io.github.adrianrevilla009.vivara.integration.application.ApiKeys
import io.github.adrianrevilla009.vivara.integration.application.CommandLog
import io.github.adrianrevilla009.vivara.integration.application.Deliveries
import io.github.adrianrevilla009.vivara.integration.application.HandledEvents
import io.github.adrianrevilla009.vivara.integration.application.Queue
import io.github.adrianrevilla009.vivara.integration.application.Refusal
import io.github.adrianrevilla009.vivara.integration.application.SigningSecret
import io.github.adrianrevilla009.vivara.integration.application.Tally
import io.github.adrianrevilla009.vivara.integration.application.Webhooks
import io.github.adrianrevilla009.vivara.integration.application.Work
import io.github.adrianrevilla009.vivara.integration.domain.Address
import io.github.adrianrevilla009.vivara.integration.domain.ApiKey
import io.github.adrianrevilla009.vivara.integration.domain.ApiKeyId
import io.github.adrianrevilla009.vivara.integration.domain.Delivery
import io.github.adrianrevilla009.vivara.integration.domain.DeliveryId
import io.github.adrianrevilla009.vivara.integration.domain.Grant
import io.github.adrianrevilla009.vivara.integration.domain.KeyName
import io.github.adrianrevilla009.vivara.integration.domain.News
import io.github.adrianrevilla009.vivara.integration.domain.Topic
import io.github.adrianrevilla009.vivara.integration.domain.Webhook
import io.github.adrianrevilla009.vivara.integration.domain.WebhookId
import io.github.adrianrevilla009.vivara.platform.idempotency.Fingerprint
import io.github.adrianrevilla009.vivara.platform.idempotency.IdempotencyKey
import io.github.adrianrevilla009.vivara.platform.kernel.Outcome
import io.github.adrianrevilla009.vivara.platform.kernel.context.Actor
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.kernel.id.UuidV7
import io.github.adrianrevilla009.vivara.platform.kernel.time.TimeSource
import io.github.adrianrevilla009.vivara.platform.testing.containers.TestPostgres
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.autoconfigure.EnableAutoConfiguration
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.context.annotation.ComponentScan
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import java.time.Instant
import java.util.UUID
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong

@SpringBootTest(
    classes = [StoresTest.App::class],
    properties = [
        "spring.flyway.locations=classpath:db/platform,classpath:db/migration",
        "spring.main.web-application-type=none",
        "vivara.accounts.url=http://localhost:1",
        "vivara.accounts.realm=vivara",
        "vivara.accounts.client-id=integration-service",
        "vivara.accounts.client-secret=secret",
    ],
)
@Suppress("LongParameterList") // one per port under test
class StoresTest
    @Autowired
    constructor(
        private val work: Work,
        private val log: CommandLog,
        private val keys: ApiKeys,
        private val webhooks: Webhooks,
        private val deliveries: Deliveries,
        private val queue: Queue,
        private val handled: HandledEvents,
        private val tally: Tally,
    ) {
        @EnableAutoConfiguration(
            excludeName = ["io.github.adrianrevilla009.vivara.platform.security.SecurityAutoConfiguration"],
        )
        @ComponentScan
        class App

        /** Ids sort by their millisecond, so each gets another. */
        private val clock = AtomicLong(System.currentTimeMillis())
        private val ids = UuidV7(TimeSource { Instant.ofEpochMilli(clock.incrementAndGet()) })
        private val gym = TenantId.new()
        private val other = TenantId.new()

        /** Long ago, so that the queue holds nothing of other tests at that time. */
        private val now = Instant.parse("2001-01-01T00:00:00Z")

        private fun key(name: String) =
            ApiKey(ApiKeyId(ids.next()), KeyName(name), setOf(Grant.MEMBERS_READ, Grant.CREDITS_MANAGE), now)

        private fun webhook(tenant: TenantId = gym): Webhook {
            val new = Webhook(WebhookId(ids.next()), Address.parse("https://example.com/a"), setOf(Topic.MEMBER), now)
            work.run(tenant) { webhooks.add(new, SECRET) }
            return new
        }

        private fun delivery(
            webhook: Webhook,
            tenant: TenantId = gym,
            due: Instant = now,
        ): Delivery {
            val news = News(UUID.randomUUID(), Topic.MEMBER, """{"b": 1,"a":"ñ"}""", setOf(ActorId.new()))
            val new = Delivery(DeliveryId(ids.next()), webhook.id, news, now, due)
            work.run(tenant) { deliveries.add(new) }
            return new
        }

        @Test
        fun `keys belong to one tenant`() {
            val first = key("Website")
            val second = key("Door")
            work.runAlone(gym) { listOf(first, second).forEach(keys::add) }

            work.run(gym) { keys.all() } shouldContainExactly listOf(first, second)
            work.run(other) { keys.all() }.shouldBeEmpty()
            work.run(other) { keys.remove(first.id) } shouldBe false
            work.run(gym) { keys.remove(first.id) } shouldBe true
            work.run(gym) { keys.all() } shouldContainExactly listOf(second)
        }

        @Test
        fun `one tenant rests and another does not`() {
            repeat(2) { work.run(gym) { keys.rest(true) } }
            listOf(gym, other).map { work.run(it) { keys.areAtRest() } } shouldContainExactly listOf(true, false)
            work.run(other) { keys.rest(false) }
            work.run(gym) { keys.areAtRest() } shouldBe true
            work.run(gym) { keys.rest(false) }
            work.run(gym) { keys.areAtRest() } shouldBe false
        }

        @Test
        fun `what waits for a webhook is due at once when it is asked for`() {
            val webhook = webhook()
            delivery(webhook, due = now.plusSeconds(9_999))
            work.run(gym) { deliveries.hurry(webhook.id, now) }
            work.run(gym) { deliveries.of(webhook.id, 9) }.single().nextAt shouldBe now
        }

        @Test
        fun `who counts before adding does it alone`() {
            Executors.newFixedThreadPool(4).use { threads ->
                val adding =
                    (1..8).map {
                        Callable { work.runAlone(gym) { if (keys.all().size < 3) keys.add(key("Key $it")) } }
                    }
                threads.invokeAll(adding).forEach { it.get() }
            }
            work.run(gym) { keys.all() } shouldHaveSize 3
        }

        @Test
        fun `a webhook keeps its secret and its state`() {
            val webhook = webhook()
            work.run(gym) { webhooks.all() } shouldContainExactly listOf(webhook)
            work.run(gym) { listOfNotNull(webhooks.secretOf(webhook.id)) } shouldContainExactly listOf(SECRET)
            work.run(other) { listOfNotNull(webhooks.secretOf(webhook.id)) }.shouldBeEmpty()
            work.run(gym) { webhooks.listening(Topic.MEMBER) } shouldContainExactly listOf(webhook)
            work.run(gym) { webhooks.listening(Topic.BOOKING) }.shouldBeEmpty()

            val off = webhook.copy(failingSince = now, isOff = true)
            work.run(gym) { webhooks.save(off) }
            work.run(gym) { listOfNotNull(webhooks.findToChange(webhook.id)) } shouldContainExactly listOf(off)
            work.run(gym) { webhooks.listening(Topic.MEMBER) }.shouldBeEmpty()

            delivery(webhook)
            work.run(gym) { webhooks.remove(webhook.id) } shouldBe true
            work.run(gym) { deliveries.of(webhook.id, 9) }.shouldBeEmpty()
            work.run(gym) { webhooks.remove(webhook.id) } shouldBe false
        }

        @Test
        fun `a delivery is claimed by one, and saved as it ended`() {
            val webhook = webhook()
            val first = delivery(webhook)
            val second = delivery(webhook)
            work.run(gym) { deliveries.of(webhook.id, 9) } shouldContainExactly listOf(second, first)
            work.run(gym) { deliveries.of(webhook.id, 1) } shouldContainExactly listOf(second)

            val until = now.plusSeconds(60)
            val claims = { at: Instant -> work.run(gym) { listOfNotNull(deliveries.claim(first.id, at, until)) } }
            claims(now) shouldContainExactly listOf(first.copy(attempts = 1, nextAt = until))
            claims(now).shouldBeEmpty()
            val arrived = claims(until).single().arrived("HTTP 200")
            work.run(gym) { deliveries.save(arrived) }
            work.run(gym) { listOfNotNull(deliveries.find(first.id)) } shouldContainExactly listOf(arrived)
            claims(until.plusSeconds(1)).shouldBeEmpty()
        }

        @Test
        fun `the queue sees all tenants, but only a few deliveries for each webhook`() {
            val mine = webhook()
            val theirs = webhook(other)
            val off = webhook(other)
            val waiting = (1..3).map { delivery(mine, due = now.minusSeconds(10L - it)) }
            val one = delivery(theirs, other)
            delivery(theirs, other, due = now.plusSeconds(1))
            delivery(off, other)
            work.run(other) { webhooks.save(off.copy(isOff = true)) }

            fun due(limit: Int) = queue.due(now, 2, limit).filter { it.tenant in setOf(gym, other) }.map { it.delivery }
            due(100) shouldContainExactly listOf(waiting[0].id, waiting[1].id, one.id)
            queue.due(now, 2, 1) shouldHaveSize 1
            // Nothing leaves for a suspended tenant.
            work.run(other) { keys.rest(true) }
            due(100) shouldContainExactly listOf(waiting[0].id, waiting[1].id)
            work.run(other) { keys.rest(false) }

            (queue.tenantsWithOlder(now.plusSeconds(1)).toSet() intersect setOf(gym, other)) shouldHaveSize 2
            work.run(gym) { deliveries.removeOlder(now.plusSeconds(1)) }
            work.run(gym) { deliveries.of(mine.id, 9) }.shouldBeEmpty()
            work.run(other) { deliveries.of(theirs.id, 9) } shouldHaveSize 2
        }

        @Test
        fun `commands and events are remembered`() {
            val attempt = IdempotencyKey("a-valid-key")

            fun once(
                what: String,
                result: Outcome<Refusal, String>,
            ) = work.run(gym) { log.once(gym, attempt, Fingerprint.of(Actor.System, what)) { result } }
            once("a", Outcome.failure(Refusal.TOO_MANY)) shouldBe Outcome.failure(Refusal.TOO_MANY)
            once("a", Outcome.success("1")) shouldBe Outcome.success("1")
            once("a", Outcome.success("2")) shouldBe Outcome.success("1")
            once("b", Outcome.success("2")) shouldBe Outcome.failure(Refusal.KEY_REUSED)

            val event = UUID.randomUUID()
            List(2) { work.run(gym) { handled.firstTime(gym, event) } } shouldContainExactly listOf(true, false)

            tally.count("arrived")
        }

        companion object {
            private val SECRET = SigningSecret.generate()

            @JvmStatic
            @DynamicPropertySource
            fun properties(registry: DynamicPropertyRegistry) =
                TestPostgres.register { name, value -> registry.add(name, value) }
        }
    }
