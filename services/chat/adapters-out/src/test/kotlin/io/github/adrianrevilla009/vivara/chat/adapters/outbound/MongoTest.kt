package io.github.adrianrevilla009.vivara.chat.adapters.outbound

import com.mongodb.MongoTimeoutException
import com.mongodb.client.MongoChangeStreamCursor
import com.mongodb.client.MongoClients
import com.mongodb.client.model.changestream.ChangeStreamDocument
import io.github.adrianrevilla009.vivara.chat.application.Converse
import io.github.adrianrevilla009.vivara.chat.application.KeepGroups
import io.github.adrianrevilla009.vivara.chat.application.KnowPeople
import io.github.adrianrevilla009.vivara.chat.application.Known
import io.github.adrianrevilla009.vivara.chat.application.Listen
import io.github.adrianrevilla009.vivara.chat.application.MEMBERS_READ
import io.github.adrianrevilla009.vivara.chat.application.NewReport
import io.github.adrianrevilla009.vivara.chat.application.Standing
import io.github.adrianrevilla009.vivara.chat.domain.Conversation
import io.github.adrianrevilla009.vivara.chat.domain.ConversationId
import io.github.adrianrevilla009.vivara.chat.domain.Label
import io.github.adrianrevilla009.vivara.chat.domain.Message
import io.github.adrianrevilla009.vivara.chat.domain.PATIENCE
import io.github.adrianrevilla009.vivara.chat.domain.Person
import io.github.adrianrevilla009.vivara.chat.domain.Report
import io.github.adrianrevilla009.vivara.chat.domain.ReportId
import io.github.adrianrevilla009.vivara.chat.domain.SenderKey
import io.github.adrianrevilla009.vivara.chat.domain.Words
import io.github.adrianrevilla009.vivara.platform.kernel.context.Actor
import io.github.adrianrevilla009.vivara.platform.kernel.context.RequestContext
import io.github.adrianrevilla009.vivara.platform.kernel.getOrNull
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.kernel.paging.Cursor
import io.github.adrianrevilla009.vivara.platform.kernel.paging.PageRequest
import io.github.adrianrevilla009.vivara.platform.kernel.paging.PageSize
import io.github.adrianrevilla009.vivara.platform.kernel.time.TimeSource
import io.github.adrianrevilla009.vivara.platform.messaging.AvroEventCodec
import io.github.adrianrevilla009.vivara.platform.testing.containers.TestMongo
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.collections.shouldNotContain
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import org.bson.Document
import org.bson.types.Binary
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.assertTimeoutPreemptively
import java.time.Duration
import java.time.Instant
import java.util.UUID
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

private val NOW = Instant.parse("2026-12-24T10:00:00Z")

/** The stores on a real MongoDB; every test has tenants of its own. */
class MongoTest {
    private val database = Storage().chatDatabase(CLIENT, "test")
    private val documents = TenantDocuments(CLIENT, database)
    private val conversations = MongoConversations(documents)
    private val messages = MongoMessages(documents)
    private val reports = MongoReports(documents)
    private val people = MongoPeople(documents)

    private val tenant = TenantId(UUID.randomUUID())
    private val eva = person("Eva")
    private val leo = person("Leo")

    private fun label(text: String) = Label.of(text).shouldNotBeNull()

    private fun person(name: String) = Person(ActorId(UUID.randomUUID()), label(name))

    private fun words(text: String) = Words.message(text).shouldNotBeNull()

    private fun keyOf(text: String) = SenderKey.of(text).shouldNotBeNull()

    private fun pair(
        one: Person = eva,
        other: Person = leo,
        at: Instant = NOW,
    ) = Conversation.begin(ConversationId(UUID.randomUUID()), null, listOf(one, other), at)

    private fun <T> run(work: () -> T): T = documents.run(tenant) { listOf(work()) }.single()

    private fun stored(conversation: Conversation) = conversation.also { run { conversations.add(it, null) } }

    @Test
    fun `a conversation is read back as it was saved, by its id, its people and its key`() {
        val pair = stored(pair())
        val group = pair.copy(id = ConversationId(UUID.randomUUID()), title = label("Runners"))
        run { conversations.add(group, eva.id to keyOf("the-first")) }
        val busy = pair.written(eva.id, NOW.plusSeconds(1)).getOrNull().shouldNotBeNull()
        run { conversations.save(busy) }

        run {
            conversations.find(pair.id) shouldBe busy
            conversations.between(leo.id, eva.id) shouldBe busy
            conversations.begun(eva.id, keyOf("the-first")) shouldBe (group to setOf(leo.id))
            conversations.begun(leo.id, keyOf("the-first")).shouldBeNull()
            conversations.allOf(leo.id).size shouldBe 2
            conversations.save(busy.without(leo.id, NOW))
        }
        run { conversations.allOf(leo.id) } shouldContainExactly listOf(group)
    }

    @Test
    fun `the list goes on where it stopped, also between two of the same moment`() {
        val all = (0..4L).map { stored(pair(eva, person("P$it"), NOW.plusSeconds(it / 2))) }
        val sorted = all.sortedWith(compareBy({ it.activeAt }, { "${it.id}" })).reversed()

        val seen = mutableListOf<Conversation>()
        var after: Cursor? = null
        do {
            val page = run { conversations.of(eva.id, PageRequest(after, PageSize(2))) }
            seen += page.items
            after = page.next
        } while (after != null)

        seen shouldContainExactly sorted
        run { conversations.of(eva.id, PageRequest(Cursor("nonsense"))) }.items.shouldBeEmpty()
        run { conversations.of(leo.id, PageRequest()) }.items.shouldBeEmpty()
    }

    @Test
    fun `nothing of another tenant is seen, changed or removed`() {
        val pair = stored(pair())
        run {
            messages.add(pair.id, Message(1, eva.id, words("Hi"), NOW), keyOf("the-first"))
            people.introduce(eva, Standing.TEAM)
            reports.add(NewReport(ReportId(UUID.randomUUID()), pair.id, 1, leo.id, words("Rude"), NOW))
        }
        val other = TenantId(UUID.randomUUID())
        documents.run(other) {
            conversations.find(pair.id).shouldBeNull()
            conversations.between(eva.id, leo.id).shouldBeNull()
            conversations.allOf(eva.id).shouldBeEmpty()
            messages.after(pair.id, 0, 9).shouldBeEmpty()
            messages.find(pair.id, 1).shouldBeNull()
            messages.sent(pair.id, eva.id, keyOf("the-first")).shouldBeNull()
            messages.hide(pair.id, 1)
            people.find(eva.id).shouldBeNull()
            people.staff().shouldBeEmpty()
            reports.open(9).shouldBeEmpty()
            documents.collection(CONVERSATIONS).remove(Document("_id", "${pair.id}"))
        }
        assertThrows<IllegalStateException> { documents.run(other) { conversations.save(pair) } }

        run { messages.find(pair.id, 1) }?.text shouldBe words("Hi")
        run { conversations.find(pair.id) } shouldBe pair
    }

    @Test
    fun `a filter that names another tenant finds nothing`() {
        val pair = stored(pair())
        val other = TenantId(UUID.randomUUID())
        val sneaky = Document("\$or", listOf(Document(TENANT, "$tenant"), Document("_id", "${pair.id}")))

        documents.run(other) { documents.collection(CONVERSATIONS).find(sneaky).toList() }.shouldBeEmpty()
        documents.run(other) {
            documents.collection(PEOPLE).add(Document(TENANT, "$tenant").append("person", "x"))
        }
        run { documents.collection(PEOPLE).count(Document("person", "x")) } shouldBe 0
    }

    @Test
    fun `without a transaction there is no document`() {
        assertThrows<IllegalStateException> { conversations.find(ConversationId(UUID.randomUUID())) }
        assertThrows<IllegalStateException> { run { stored(pair()) } }
    }

    @Test
    fun `work that fails leaves nothing behind`() {
        val pair = pair()
        assertThrows<IllegalArgumentException> {
            run {
                conversations.add(pair, null)
                require(false) { "Something went wrong" }
            }
        }

        run { conversations.allOf(eva.id) }.shouldBeEmpty()
    }

    @Test
    fun `many who write at once, and everything twice, get numbers without gaps or doubles`() {
        val pair = stored(pair())
        val converse = Converse(documents, people, conversations, messages, TimeSource.fixed(NOW))
        run { listOf(eva, leo).forEach { people.introduce(it, Standing.TEAM) } }

        val work =
            (0..39).map { number ->
                Callable {
                    val context = RequestContext(tenant, Actor.User(if (number % 2 == 0) eva.id else leo.id))
                    val name = "message-${number % 20}"
                    converse.write(context, pair.id, keyOf(name), words(name)).getOrNull()
                }
            }
        val sent = Executors.newVirtualThreadPerTaskExecutor().use { all -> all.invokeAll(work).map { it.get() } }

        val stored = run { messages.after(pair.id, 0, 99) }
        stored.map { it.number } shouldContainExactly (1L..20L).toList()
        stored.map { it.number }.toSet() shouldBe sent.map { it?.number }.toSet()
        run { conversations.find(pair.id) }?.last shouldBe 20
    }

    @Test
    fun `two who begin at once share one conversation`() {
        val know = KnowPeople(documents, people, conversations, TimeSource.fixed(NOW))
        val groups = KeepGroups(documents, people, conversations, TimeSource.fixed(NOW))
        val staff = setOf(MEMBERS_READ)
        val pairs =
            (0..7).map { number ->
                val (me, other) = if (number % 2 == 0) eva to leo else leo to eva
                { know.writeTo(RequestContext(tenant, Actor.User(me.id), staff), me.name, other.id, other.name) }
            }
        val group = {
            val context = RequestContext(tenant, Actor.User(eva.id), staff)
            groups.begin(context, keyOf("the-first"), eva.name, label("Runners"), listOf(leo))
        }

        atOnce(pairs).map { it.getOrNull().shouldNotBeNull() }.toSet().size shouldBe 1
        atOnce(List(8) { group }).map { it.getOrNull().shouldNotBeNull() }.toSet().size shouldBe 1
    }

    private fun <T> atOnce(work: List<() -> T>): List<T> =
        Executors.newVirtualThreadPerTaskExecutor().use { all ->
            all.invokeAll(work.map { Callable(it) }).map { it.get() }
        }

    @Test
    fun `whoever leaves while somebody begins with them does not stay in there`() {
        run { people.introduce(leo, Standing.CLIENT) }
        val groups = KeepGroups(documents, people, conversations, TimeSource.fixed(NOW))
        val know = KnowPeople(documents, people, conversations, TimeSource.fixed(NOW))
        val context = RequestContext(tenant, Actor.User(eva.id), setOf(MEMBERS_READ))
        val begin = { groups.begin(context, keyOf("${UUID.randomUUID()}"), eva.name, label("Runners"), listOf(leo)) }

        atOnce(
            List(6) { begin } + { know.follow(tenant, leo.id, here = false, Standing.CLIENT, NOW) },
        )

        run { conversations.allOf(leo.id) }.shouldBeEmpty()
    }

    @Test
    fun `a database that is away is no reason to wait for minutes`() {
        MongoClients.create("mongodb://127.0.0.1:1/?replicaSet=rs0&serverSelectionTimeoutMS=200").use { nowhere ->
            val away = TenantDocuments(nowhere, nowhere.getDatabase("test"))
            assertTimeoutPreemptively(Duration.ofSeconds(5)) {
                assertThrows<MongoTimeoutException> { away.run(tenant) { away.collection(PEOPLE).count(Document()) } }
            }
        }
    }

    @Test
    fun `messages are read forward, backward and by their key`() {
        val id = stored(pair()).id
        run {
            (1L..5).forEach {
                messages.add(id, Message(it, eva.id, words("$it"), NOW.plusSeconds(it)), keyOf("number-$it"))
            }
        }

        run {
            messages.after(id, 2, 2).map { it.number } shouldContainExactly listOf(3, 4)
            messages.before(id, 5, 1, 2).map { it.number } shouldContainExactly listOf(3, 4)
            messages.before(id, Long.MAX_VALUE, 4, 9).map { it.number } shouldContainExactly listOf(4, 5)
            messages.sent(id, eva.id, keyOf("number-3")) shouldBe Message(3, eva.id, words("3"), NOW.plusSeconds(3))
            messages.sent(id, leo.id, keyOf("number-3")).shouldBeNull()
            messages.countSince(eva.id, NOW.plusSeconds(3)) shouldBe 2
        }
        run { messages.hide(id, 3) }
        run { messages.find(id, 3) }?.text.shouldBeNull()
    }

    @Test
    fun `staff who introduced themselves are listed until they leave`() {
        run {
            people.introduce(leo, Standing.CLIENT)
            people.introduce(eva, Standing.TEAM)
        }
        run { people.staff() } shouldContainExactly listOf(eva)
        run { people.find(leo.id) } shouldBe Known(leo.name, Standing.CLIENT, here = true)

        run { people.note(eva.id, here = false, Standing.TEAM, NOW) } shouldBe true
        run { people.note(eva.id, here = true, Standing.TEAM, NOW) } shouldBe false
        // A token from before does not count more than the news.
        run { people.introduce(eva.copy(name = label("Eva B")), Standing.CLIENT) }
        run { people.find(eva.id) } shouldBe Known(label("Eva B"), Standing.TEAM, here = false)
        run { people.staff() }.shouldBeEmpty()
    }

    @Test
    fun `several reports of one message are one, until it is decided`() {
        val id = ConversationId(UUID.randomUUID())
        val first = NewReport(ReportId(UUID.randomUUID()), id, 7, leo.id, words("Rude"), NOW)
        run {
            reports.add(first)
            reports.add(first.copy(id = ReportId(UUID.randomUUID()), reason = words("Very rude")))
            reports.add(first.copy(id = ReportId(UUID.randomUUID()), reporter = eva.id, reason = words("Bad")))
        }

        val open = run { reports.open(9) }.single()
        run { listOf(leo.id, eva.id, ActorId.new()).map(reports::countOpenOf) } shouldBe listOf(1, 1, 0)
        open.id shouldBe first.id
        open.number shouldBe 7
        open.hidden.shouldBeNull()
        open.reasons shouldContainExactly listOf(words("Very rude"), words("Bad"))
        run {
            reports.decide(first.id, hidden = true, eva.id, NOW)
            reports.find(first.id)?.hidden shouldBe true
            reports.countOpenOf(leo.id) shouldBe 0
        }
        run { reports.open(9) }.shouldBeEmpty()
    }

    @Test
    fun `conversations with somebody to tell are found in every tenant, once their time has come`() {
        val waiting = pair().written(eva.id, NOW).getOrNull().shouldNotBeNull()
        stored(waiting)
        val rounds = MongoRounds(database)

        rounds.toTell(NOW + PATIENCE) shouldContain (tenant to waiting.id)
        rounds.toTell((NOW + PATIENCE).minusMillis(1)) shouldNotContain (tenant to waiting.id)
        run { conversations.save(waiting.read(leo.id, 1)) }
        rounds.toTell(NOW + PATIENCE) shouldNotContain (tenant to waiting.id)
    }

    @Test
    fun `events are seen in the log and leave nothing in the collection`() {
        val outbox = MongoOutbox(documents)
        val pair = pair().written(eva.id, NOW).getOrNull().shouldNotBeNull()
        val context = RequestContext(tenant, Actor.User(eva.id))
        val report =
            Report(ReportId(UUID.randomUUID()), pair.id, Message(1, leo.id, words("Hi"), NOW), leo.name, listOf())
        database
            .getCollection(
                OUTBOX,
            ).watch(listOf(Document("\$match", Document("operationType", "insert"))))
            .cursor()
            .use {
                run {
                    OutboxChatEvents(outbox).waiting(tenant, pair, pair.members[1], eva.name, NOW)
                    val log = OutboxModerationLog(outbox, TimeSource.fixed(NOW))
                    log.read(context, listOf(report))
                    log.decided(context, report.id, hidden = true)
                }
                val events = List(3) { _ -> it.soon() }

                events.map { one -> one.getString("aggregatetype") } shouldContainExactly
                    listOf("chat.conversation.v1", "audit.entry.v1", "audit.entry.v1")
                events.map { one -> one.getString(TENANT) }.toSet() shouldBe setOf("$tenant")
                val payload = events.first().get("payload", Binary::class.java).data
                val event = AvroEventCodec.load("events/messages-waiting/v1").decode(payload)
                "${event["personId"]}" shouldBe "${leo.id}"
                "${event["from"]}" shouldBe "Eva"
                event["number"] shouldBe 1L
            }
        run { documents.collection(OUTBOX).count(Document()) } shouldBe 0
    }

    /** The next event; `next()` would wait for ever. */
    private fun MongoChangeStreamCursor<ChangeStreamDocument<Document>>.soon(): Document =
        generateSequence { tryNext()?.fullDocument ?: Document().also { Thread.sleep(50) } }
            .take(200)
            .firstOrNull { it.isNotEmpty() }
            .shouldNotBeNull()

    @Test
    fun `whoever listens hears of a change, whichever instance made it`() {
        val listen = Listen()
        val heard = LinkedBlockingQueue<String>()
        listen.join(tenant, leo.id) { heard += "$it" }.shouldNotBeNull()
        val clock = AtomicReference(NOW)
        val feed = ChangeFeed(database, listen) { clock.get() }
        feed.start()
        try {
            heard.poll(10, TimeUnit.SECONDS) shouldBe "null" // connected: look at everything
            val pair = stored(pair())
            heard.poll(10, TimeUnit.SECONDS) shouldBe "${pair.id}"
            val gone = pair.without(leo.id, NOW)
            run { conversations.save(gone) }
            heard.poll(10, TimeUnit.SECONDS) shouldBe "${pair.id}"

            clock.set(NOW.plusSeconds(60))
            run { conversations.save(gone.copy(last = 7)) }
            val other = stored(pair(leo, person("Mia")))
            heard.poll(10, TimeUnit.SECONDS) shouldBe "${other.id}"
        } finally {
            feed.stop()
        }
        feed.isRunning shouldBe false
    }

    private companion object {
        val CLIENT = MongoClients.create(TestMongo.uri)
    }
}
