package io.github.adrianrevilla009.vivara.chat.adapters.outbound

import com.mongodb.client.MongoClients
import io.github.adrianrevilla009.vivara.chat.application.Converse
import io.github.adrianrevilla009.vivara.chat.application.KeepGroups
import io.github.adrianrevilla009.vivara.chat.application.KnowPeople
import io.github.adrianrevilla009.vivara.chat.application.MEMBERS_READ
import io.github.adrianrevilla009.vivara.chat.application.NewReport
import io.github.adrianrevilla009.vivara.chat.domain.ConversationId
import io.github.adrianrevilla009.vivara.chat.domain.Label
import io.github.adrianrevilla009.vivara.chat.domain.Person
import io.github.adrianrevilla009.vivara.chat.domain.ReportId
import io.github.adrianrevilla009.vivara.chat.domain.SenderKey
import io.github.adrianrevilla009.vivara.chat.domain.Words
import io.github.adrianrevilla009.vivara.platform.kernel.Outcome
import io.github.adrianrevilla009.vivara.platform.kernel.context.Actor
import io.github.adrianrevilla009.vivara.platform.kernel.context.RequestContext
import io.github.adrianrevilla009.vivara.platform.kernel.getOrNull
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.kernel.time.TimeSource
import io.github.adrianrevilla009.vivara.platform.privacy.ErasureAnswer
import io.github.adrianrevilla009.vivara.platform.privacy.PrivacyMessages
import io.github.adrianrevilla009.vivara.platform.testing.containers.TestMongo
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import org.junit.jupiter.api.Test
import java.time.Instant
import java.util.UUID

private val NOW = Instant.parse("2026-12-24T10:00:00Z")

class PersonalStoreTest {
    private val database = Storage().chatDatabase(CLIENT, "personal")
    private val documents = TenantDocuments(CLIENT, database)
    private val conversations = MongoConversations(documents)
    private val messages = MongoMessages(documents)
    private val reports = MongoReports(documents)
    private val people = MongoPeople(documents)
    private val time = TimeSource.fixed(NOW)
    private val know = KnowPeople(documents, people, conversations, time)
    private val groups = KeepGroups(documents, people, conversations, time)
    private val converse = Converse(documents, people, conversations, messages, time)
    private val store = PersonalStore(documents, MongoPlaces(database), know, MongoOutbox(documents), time)

    private val gym = TenantId.new()
    private val studio = TenantId.new()
    private val ana = person("Ana")
    private val ben = person("Ben")
    private val eva = person("Eva")

    private fun person(name: String) = Person(ActorId.new(), Label.of(name).shouldNotBeNull())

    private fun Person.at(tenant: TenantId) = RequestContext(tenant, Actor.User(id), setOf(MEMBERS_READ))

    private fun Person.write(
        tenant: TenantId,
        id: ConversationId,
        text: String,
    ) {
        val words = Words.message(text).shouldNotBeNull()
        converse.write(at(tenant), id, SenderKey.of("the-same-key").shouldNotBeNull(), words).ok()
    }

    private fun <T> Outcome<*, T>.ok(): T & Any = getOrNull().shouldNotBeNull()

    private fun report(
        tenant: TenantId,
        id: ConversationId,
        number: Long,
        by: Person,
    ) = documents.run(tenant) {
        val reason = Words.reason("${by.name} says").shouldNotBeNull()
        ReportId(UUID.randomUUID()).also { reports.add(NewReport(it, id, number, by.id, reason, NOW)) }
    }

    /** Everything that is stored, as text. */
    private fun everything() =
        database.listCollectionNames().toList().flatMap { name ->
            database
                .getCollection(name)
                .find()
                .map { it.toJson() }
                .toList()
        }

    @Test
    fun `whoever goes takes their words along, and others keep theirs`() {
        val pair = know.writeTo(ana.at(gym), ana.name, ben.id, ben.name).ok()
        val key = SenderKey.of("group-key").shouldNotBeNull()
        val group = groups.begin(eva.at(studio), key, eva.name, eva.name, listOf(ana, ben)).ok()
        val own = groups.begin(ana.at(studio), key, ana.name, ana.name, listOf(ben)).ok()
        ana.write(gym, pair, "Words of Ana")
        ben.write(gym, pair, "Words of Ben")
        ana.write(studio, group, "More of Ana")
        ben.write(studio, group, "More of Ben")
        report(gym, pair, 1, ben)
        report(gym, pair, 2, ana)
        val kept = report(studio, group, 2, ana)
        report(studio, group, 2, eva)
        documents.run(studio) {
            reports
                .open(9)
                .single()
                .id
                .let { reports.decide(it, false, ana.id, NOW) }
        }

        val rows = mutableListOf<Pair<String, String>>()
        store.export(ana.id) { section, json -> rows += section to json }
        rows.map { it.first }.distinct() shouldBe listOf("profile", "conversations", "messages", "reports")
        rows.joinToString { it.second }.let {
            it shouldContain "Words of Ana"
            it shouldContain "Ana says"
            it shouldContain "\"writtenAt\": \"2026-12-24T10:00:00Z\""
            listOf("${ben.id}", "${eva.id}", "Ben", "Eva says").forEach { other -> it shouldNotContain other }
        }

        repeat(2) { round ->
            val answer = ErasureAnswer(UUID.randomUUID(), ana.id, "chat", round + 1)
            store.erase(ana.id, PrivacyMessages.answer(UUID.randomUUID(), answer, NOW))
            everything().filter { "${ana.id}" in it || "Ana" in it.replace("\"title\": \"Ana\"", "") }.shouldBeEmpty()
        }

        val left = converse.find(ben.at(gym), pair).ok()
        left.members.size shouldBe 2
        left.moderated shouldBe 1
        documents.run(gym) { messages.after(pair, 0, 9) }.map { it.text?.value } shouldBe listOf(null, "Words of Ben")
        documents.run(gym) { listOf(reports.open(9).size) }.single() shouldBe 0
        converse
            .find(ben.at(studio), group)
            .ok()
            .members
            .map { it.person } shouldBe listOf(eva, ben)
        converse
            .find(ben.at(studio), own)
            .ok()
            .members
            .map { it.person } shouldBe listOf(ben)
        documents
            .run(studio) { listOf(reports.find(kept)) }
            .single()
            ?.reasons
            ?.map { it.value } shouldBe
            listOf("Eva says")
        store.export(ana.id) { _, json -> error(json) }
    }

    private companion object {
        val CLIENT = MongoClients.create(TestMongo.uri)
    }
}
