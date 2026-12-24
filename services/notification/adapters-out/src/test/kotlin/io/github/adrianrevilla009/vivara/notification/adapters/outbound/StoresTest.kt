package io.github.adrianrevilla009.vivara.notification.adapters.outbound

import io.github.adrianrevilla009.vivara.notification.application.Attempts
import io.github.adrianrevilla009.vivara.notification.application.Contacts
import io.github.adrianrevilla009.vivara.notification.application.Members
import io.github.adrianrevilla009.vivara.notification.application.Messages
import io.github.adrianrevilla009.vivara.notification.application.Queue
import io.github.adrianrevilla009.vivara.notification.application.Subscriptions
import io.github.adrianrevilla009.vivara.notification.application.Tally
import io.github.adrianrevilla009.vivara.notification.application.Trail
import io.github.adrianrevilla009.vivara.notification.application.Work
import io.github.adrianrevilla009.vivara.notification.domain.BookingId
import io.github.adrianrevilla009.vivara.notification.domain.Channel
import io.github.adrianrevilla009.vivara.notification.domain.ClassFacts
import io.github.adrianrevilla009.vivara.notification.domain.Contact
import io.github.adrianrevilla009.vivara.notification.domain.EmailAddress
import io.github.adrianrevilla009.vivara.notification.domain.Kind
import io.github.adrianrevilla009.vivara.notification.domain.Language
import io.github.adrianrevilla009.vivara.notification.domain.Message
import io.github.adrianrevilla009.vivara.notification.domain.MessageId
import io.github.adrianrevilla009.vivara.notification.domain.Preferences
import io.github.adrianrevilla009.vivara.notification.domain.Reader
import io.github.adrianrevilla009.vivara.notification.domain.Subscription
import io.github.adrianrevilla009.vivara.platform.kernel.context.Actor
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.kernel.id.UuidV7
import io.github.adrianrevilla009.vivara.platform.testing.containers.TestPostgres
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.collections.shouldNotContain
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.autoconfigure.EnableAutoConfiguration
import org.springframework.boot.kafka.autoconfigure.KafkaAutoConfiguration
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.context.annotation.ComponentScan
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.Callable
import java.util.concurrent.Executors

@Suppress("LongParameterList") // one per port under test
@SpringBootTest(
    classes = [StoresTest.App::class],
    properties = [
        "spring.flyway.locations=classpath:db/platform,classpath:db/migration",
        "spring.mail.host=localhost",
        "vivara.mail.from=x",
        "vivara.mail.app-url=x",
    ],
)
class StoresTest
    @Autowired
    constructor(
        private val work: Work,
        private val contacts: Contacts,
        private val subscriptions: Subscriptions,
        private val members: Members,
        private val messages: Messages,
        private val attempts: Attempts,
        private val queue: Queue,
        private val trail: Trail,
        private val tally: Tally,
        private val jdbc: JdbcClient,
    ) {
        @EnableAutoConfiguration(
            exclude = [KafkaAutoConfiguration::class],
            excludeName = ["io.github.adrianrevilla009.vivara.platform.messaging.MessagingAutoConfiguration"],
        )
        @ComponentScan
        class App

        private val ana = Reader(TenantId.new(), ActorId.new())
        private val ben = Reader(ana.tenant, ActorId.new())
        private val now = Instant.parse("2099-06-01T10:00:00Z")
        private val operator = Actor.Operator(ActorId.new())
        private val booking = BookingId(UuidV7.generate())
        private val contact = Contact(EmailAddress("ana@example.com"), Language.SPANISH, ZoneId.of("Europe/Madrid"))

        private val browser =
            checkNotNull(
                Subscription.of(
                    "https://push.example.com/a",
                    PushKeys.properties.publicKey,
                    "AAAAAAAAAAAAAAAAAAAAAA",
                    PushKeys.properties.hosts,
                ),
            )

        private fun <T : Any> run(work: () -> T) = this.work.run(ana.tenant, work)

        private fun message(
            kind: Kind = Kind.REMINDER,
            channel: Channel = Channel.EMAIL,
            reader: Reader = ana,
            startsAt: Instant = now + Duration.ofDays(2),
        ) = Message(
            MessageId(UuidV7.generate()),
            reader,
            booking,
            kind,
            channel,
            ClassFacts("Yoga", "Centro", contact.zone, startsAt),
            now,
        ).also { run { messages.add(it) } }

        private fun due(channel: Channel = Channel.EMAIL) = queue.due(channel, now, 1000).map { it.second }

        private fun state(id: MessageId) =
            run {
                jdbc
                    .sql(
                        "SELECT state FROM message WHERE id = ?",
                    ).param(id.value)
                    .query(String::class.java)
                    .single()
            }

        private fun claim(
            message: Message,
            at: Instant = now,
        ) = run { listOfNotNull(attempts.claim(message.id, at, at + Duration.ofMinutes(5))) }.singleOrNull()

        @Test
        fun `contacts and browsers survive the database and go together`() {
            run { listOfNotNull(contacts.find(ana)) }.shouldBeEmpty()
            val awake = contact.copy(email = null, preferences = Preferences(false, false, null, Duration.ofHours(3)))
            listOf(contact, awake, contact).forEach {
                run { contacts.save(ana, it) }
                run { listOfNotNull(contacts.find(ana)) } shouldContainExactly listOf(it)
            }

            repeat(2) { run { subscriptions.save(ana, browser) } }
            run { subscriptions.of(ana) }.map { it.endpoint } shouldContainExactly listOf(browser.endpoint)
            run { subscriptions.of(ben) }.shouldBeEmpty()
            run { subscriptions.remove(ben, browser.id) }
            run { contacts.forget(ana) }
            run { subscriptions.of(ana) }.shouldBeEmpty()
        }

        @Test
        fun `a browser belongs to the last who subscribed`() {
            listOf(ana, ben).forEach { run { contacts.save(it, contact) } }
            run { subscriptions.save(ana, browser) }
            run { subscriptions.save(ben, browser) }

            run { subscriptions.of(ana) }.shouldBeEmpty()
            run { subscriptions.of(ben) }.size shouldBe 1
        }

        @Test
        fun `a stored address that is no known push service is left out`() {
            run { contacts.save(ana, contact) }
            run {
                jdbc
                    .sql(
                        """
                        INSERT INTO subscription (id, tenant_id, person_id, endpoint, key, secret)
                        VALUES (?, ?, ?, 'https://vivara-rw.vivara-postgres.svc/a', ?, ?)
                        """.trimIndent(),
                    ).params(
                        UuidV7.generate(),
                        ana.tenant.value,
                        ana.person.value,
                        Curve.bytes(PushKeys.pair.public),
                        ByteArray(16),
                    ).update()
            }

            run { subscriptions.of(ana) }.shouldBeEmpty()
        }

        @Test
        fun `only the newest word about a member counts`() {
            run { members.hasLeft(ana) } shouldBe false

            run { members.note(ana, true, now) } shouldBe true
            run { members.note(ana, false, now - Duration.ofSeconds(1)) } shouldBe false
            run { members.hasLeft(ana) } shouldBe false
            run { members.note(ana, false, now + Duration.ofSeconds(1)) } shouldBe true
            run { members.hasLeft(ana) } shouldBe true
        }

        @Test
        fun `only the newest change of a booking is news`() {
            fun isNews(revision: Long) = run { messages.isNews(booking, revision, now) }

            listOf(2L, 1L, 2L, 3L).map(::isNews) shouldContainExactly listOf(true, false, false, true)
        }

        @Test
        fun `one of many claims a message, until the claim ends`() {
            val message = message()
            due() shouldContain message.id
            due(Channel.PUSH) shouldNotContain message.id

            val claims =
                Executors.newFixedThreadPool(8).use { pool ->
                    pool.invokeAll(List(8) { Callable { claim(message) } }).mapNotNull { it.get() }
                }

            claims shouldContainExactly listOf(message.copy(attempts = 1))
            due() shouldNotContain message.id
            claim(message, now + Duration.ofMinutes(5))?.attempts shouldBe 2
        }

        @Test
        fun `a message is postponed, sent, skipped or failed`() {
            val (wait, sent) = List(2) { message() }
            val (skipped, failed) = List(2) { message() }
            listOf(wait, sent, skipped, failed).forEach(::claim)
            run {
                attempts.postpone(wait.id, now)
                attempts.sent(sent.id, now)
                attempts.skip(skipped.id)
                attempts.failed(failed.id, "busy", now)
            }
            claim(wait)?.attempts shouldBe 1
            listOf(sent, skipped).map { state(it.id) } shouldContainExactly listOf("SENT", "SKIPPED")
            claim(failed)?.attempts shouldBe 2

            run { attempts.failed(failed.id, "busy", null) }

            due() shouldNotContain failed.id
            val listed = queue.failed(operator, null, 100).single { it.message.id == failed.id }
            listed.reason shouldBe "busy"
            queue.failed(operator, failed.id, 100).map { it.message.id } shouldNotContain failed.id
            queue.tenantOf(operator, failed.id) shouldBe ana.tenant
            queue.tenantOf(operator, MessageId(UuidV7.generate())) shouldBe null
            run { attempts.retry(failed.id, now) } shouldBe true
            run { attempts.retry(failed.id, now) } shouldBe false
            claim(failed)?.attempts shouldBe 1
        }

        @Test
        fun `what is cancelled during an attempt stays cancelled`() {
            val (first, second) = List(2) { message() }
            claim(first)
            run { attempts.failed(second.id, "busy", null) }
            val other = message(reader = ben)

            run { messages.cancelAll(ana) }
            run { attempts.sent(first.id, now) }

            listOf(first, second, other).map { state(it.id) } shouldContainExactly
                listOf("CANCELLED", "CANCELLED", "PENDING")
            run { messages.cancel(booking) }
            state(other.id) shouldBe "CANCELLED"
        }

        @Test
        fun `reminders move with the preference, other messages do not`() {
            val reminders = listOf(message(), message(Kind.APPOINTMENT_REMINDER))
            val confirmed = message(Kind.CONFIRMED)
            val his = message(reader = ben)
            val before = now - Duration.ofDays(1)

            run { messages.moveReminders(ana, Duration.ofHours(3), before) }

            fun due(at: Instant) = queue.due(Channel.EMAIL, at, 1000).map { it.second }
            reminders.forEach {
                val moved = it.about.startsAt - Duration.ofHours(3)
                due(moved - Duration.ofSeconds(1)) shouldNotContain it.id
                due(moved) shouldContain it.id
            }
            listOf(confirmed, his).forEach { due() shouldContain it.id }
        }

        @Test
        fun `old messages go`() {
            val end = Instant.parse("2001-01-01T00:00:00Z")
            val old = message(startsAt = end - Duration.ofSeconds(1))
            val kept = message(startsAt = end)
            queue.withOld(end) shouldContain ana.tenant

            run { attempts.deleteOld(end) }

            queue.withOld(end) shouldNotContain ana.tenant
            queue.tenantOf(operator, old.id) shouldBe null
            queue.tenantOf(operator, kept.id) shouldBe ana.tenant
        }

        @Test
        fun `what operators do is recorded inside the work`() {
            run { trail.retried(ana.tenant, operator, MessageId(UuidV7.generate())) }
            work.run(TenantId.PLATFORM) { trail.listed(operator) }
            tally.count(Channel.EMAIL, "sent")
        }

        companion object {
            @JvmStatic
            @DynamicPropertySource
            fun properties(registry: DynamicPropertyRegistry) {
                TestPostgres.register { name, value -> registry.add(name, value) }
                registry.add("vivara.push.public-key") { PushKeys.properties.publicKey }
                registry.add("vivara.push.private-key") { PushKeys.properties.privateKey }
                registry.add("vivara.push.contact") { PushKeys.properties.contact }
                registry.add("vivara.push.hosts") { "push.example.com" }
            }
        }
    }
