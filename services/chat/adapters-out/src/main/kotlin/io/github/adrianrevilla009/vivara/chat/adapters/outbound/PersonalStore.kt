package io.github.adrianrevilla009.vivara.chat.adapters.outbound

import com.mongodb.client.MongoDatabase
import com.mongodb.client.model.Aggregates.set
import com.mongodb.client.model.Field
import com.mongodb.client.model.Filters.and
import com.mongodb.client.model.Filters.eq
import com.mongodb.client.model.Filters.exists
import com.mongodb.client.model.Sorts.ascending
import com.mongodb.client.model.Updates
import com.mongodb.client.model.Updates.combine
import com.mongodb.client.model.Updates.inc
import com.mongodb.client.model.Updates.pull
import com.mongodb.client.model.Updates.unset
import io.github.adrianrevilla009.vivara.chat.application.KnowPeople
import io.github.adrianrevilla009.vivara.chat.application.Standing
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.kernel.time.TimeSource
import io.github.adrianrevilla009.vivara.platform.privacy.ErasableData
import io.github.adrianrevilla009.vivara.platform.privacy.PrivacyMessage
import org.bson.BsonNull
import org.bson.Document
import org.bson.conversions.Bson
import org.springframework.stereotype.Component
import java.util.Date
import java.util.UUID

/** Finds the tenants where something about a person is, and says nothing but which. */
@Component
class MongoPlaces(
    private val database: MongoDatabase,
) {
    fun of(person: ActorId): Set<TenantId> =
        listOf(
            PEOPLE to eq("person", "$person"),
            CONVERSATIONS to eq("members.id", "$person"),
            CONVERSATIONS to eq("askedFor", "$person"),
            MESSAGES to eq("author", "$person"),
            REPORTS to exists("reasons.$person"),
            REPORTS to eq("decision.by", "$person"),
        ).flatMapTo(mutableSetOf()) { (collection, filter) ->
            database.getCollection(collection).distinct(TENANT, filter, String::class.java).map(TenantId::parse)
        }
}

/**
 * What the chat holds about a person, and what goes with them. Their messages keep a number and lose text and
 * author, because others read on around them. What others wrote stays, also in a conversation of two.
 */
@Component
class PersonalStore(
    private val documents: TenantDocuments,
    private val places: MongoPlaces,
    private val know: KnowPeople,
    private val outbox: MongoOutbox,
    private val time: TimeSource,
) : ErasableData {
    private val conversations get() = documents.collection(CONVERSATIONS)
    private val messages get() = documents.collection(MESSAGES)
    private val reports get() = documents.collection(REPORTS)
    private val people get() = documents.collection(PEOPLE)

    override fun export(
        person: ActorId,
        row: (section: String, json: String) -> Unit,
    ) {
        val tenants = places.of(person)
        SECTIONS.forEach { section -> tenants.forEach { export(section, it, person, row) } }
    }

    private fun export(
        section: Section,
        tenant: TenantId,
        person: ActorId,
        row: (section: String, json: String) -> Unit,
    ) = documents.run(tenant) {
        val all = documents.collection(section.collection).find(section.filter(person))
        all.sort(ascending("conversation", "number")).forEach { row(section.name, it.shownTo(person).toJson()) }
    }

    override fun erase(
        person: ActorId,
        answer: PrivacyMessage,
    ) {
        places.of(person).forEach { tenant ->
            // First as if they had left the tenant: nobody waits for them any more, and open pages hear of it.
            know.follow(tenant, person, here = false, Standing.CLIENT, time.now())
            documents.run(tenant) {
                forgetReports(person)
                forgetMessages(person)
                forgetMembership(person)
            }
        }
        documents.run(TenantId.PLATFORM) {
            with(answer) { outbox.append(id, stream, key, type, payload) }
        }
    }

    private fun forgetReports(person: ActorId) {
        reports.find(exists("_id")).toList().forEach { report ->
            val about = messages.first(at(report))?.getString("author") == "$person"
            val reasons = report.get("reasons", Document::class.java)
            when {
                about || reasons.keys == setOf("$person") -> reports.remove(eq(report.getString("_id")))
                "$person" in reasons -> reports.change(eq(report.getString("_id")), unset("reasons.$person"))
            }
        }
        reports.changeAll(eq("decision.by", "$person"), listOf(set(Field("decision.by", "$NOBODY"))))
    }

    private fun forgetMessages(person: ActorId) {
        messages.changeAll(
            eq("author", "$person"),
            listOf(
                set(
                    Field("author", "$NOBODY"),
                    Field("text", BsonNull.VALUE),
                    Field("hidden", true),
                    // Keys of several who are gone must not meet.
                    Field("key", Document("\$concat", listOf("erased ", Document("\$toString", "\$number")))),
                ),
            ),
        )
    }

    private fun forgetMembership(person: ActorId) {
        // The other one of two stays, so somebody has to be there; in a group nobody misses the entry.
        conversations.find(and(eq("members.id", "$person"), exists("title", false))).toList().forEach { pair ->
            val nameless =
                combine(Updates.set("members.$.id", "${UUID.randomUUID()}"), Updates.set("members.$.name", GONE))
            conversations.change(
                and(eq(pair.getString("_id")), eq("members.id", "$person")),
                combine(nameless, unset("pair"), inc("moderated", 1)),
            )
        }
        conversations.find(eq("members.id", "$person")).toList().forEach { group ->
            conversations.change(
                eq(group.getString("_id")),
                combine(pull("members", eq("id", "$person")), inc("moderated", 1)),
            )
        }
        conversations.find(eq("askedFor", "$person")).toList().forEach { group ->
            conversations.change(eq(group.getString("_id")), pull("askedFor", "$person"))
        }
        conversations.changeAll(
            Document("begun", Document("\$regex", "^$person ")),
            listOf(Document("\$unset", listOf("begun", "askedFor"))),
        )
        people.remove(eq("person", "$person"))
    }

    private fun at(report: Document): Bson =
        and(eq("conversation", report.getString("conversation")), eq("number", report.getLong("number")))

    private class Section(
        val name: String,
        val collection: String,
        val filter: (ActorId) -> Bson,
    )

    /** Only what is theirs: not who else is in a conversation, nor why others reported a message. */
    private fun Document.shownTo(person: ActorId): Document {
        val shown = Document(this - OTHERS)
        getList("members", Document::class.java)?.find { it.getString("id") == "$person" }?.let {
            shown["member"] = Document(it).readable()
        }
        get("reasons", Document::class.java)?.let { shown["reason"] = it["$person"] }
        return shown.readable()
    }

    private fun Document.readable() =
        apply {
            replaceAll { _, value ->
                (value as? Date)?.toInstant()?.toString()
                    ?: value
            }
        }

    private companion object {
        /** Whoever wrote is not known any more. */
        val NOBODY = UUID(0, 0)

        /** The web app says "former member" for it, in the language of who reads. */
        const val GONE = "-"

        val OTHERS = setOf("members", "here", "pair", "begun", "askedFor", "reasons", "decision", "held")

        val SECTIONS =
            listOf(
                Section("profile", PEOPLE) { eq("person", "$it") },
                Section("conversations", CONVERSATIONS) { eq("members.id", "$it") },
                Section("messages", MESSAGES) { eq("author", "$it") },
                Section("reports", REPORTS) { exists("reasons.$it") },
            )
    }
}
