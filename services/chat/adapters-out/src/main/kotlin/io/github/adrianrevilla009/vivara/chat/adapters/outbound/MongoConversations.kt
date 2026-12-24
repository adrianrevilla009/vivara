package io.github.adrianrevilla009.vivara.chat.adapters.outbound

import com.mongodb.client.MongoDatabase
import com.mongodb.client.model.Filters.and
import com.mongodb.client.model.Filters.empty
import com.mongodb.client.model.Filters.eq
import com.mongodb.client.model.Filters.lt
import com.mongodb.client.model.Filters.lte
import com.mongodb.client.model.Filters.or
import com.mongodb.client.model.Projections.include
import com.mongodb.client.model.Sorts.descending
import com.mongodb.client.model.Updates.combine
import com.mongodb.client.model.Updates.set
import com.mongodb.client.model.Updates.unset
import io.github.adrianrevilla009.vivara.chat.application.Conversations
import io.github.adrianrevilla009.vivara.chat.application.Rounds
import io.github.adrianrevilla009.vivara.chat.domain.Conversation
import io.github.adrianrevilla009.vivara.chat.domain.ConversationId
import io.github.adrianrevilla009.vivara.chat.domain.Label
import io.github.adrianrevilla009.vivara.chat.domain.Member
import io.github.adrianrevilla009.vivara.chat.domain.Person
import io.github.adrianrevilla009.vivara.chat.domain.SenderKey
import io.github.adrianrevilla009.vivara.chat.domain.tellAt
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.kernel.paging.Cursor
import io.github.adrianrevilla009.vivara.platform.kernel.paging.Page
import io.github.adrianrevilla009.vivara.platform.kernel.paging.PageRequest
import org.bson.Document
import org.bson.conversions.Bson
import org.springframework.stereotype.Component
import java.time.Instant
import java.util.Date

@Component
class MongoConversations(
    private val documents: TenantDocuments,
) : Conversations {
    private val all get() = documents.collection(CONVERSATIONS)

    override fun find(id: ConversationId) = all.first(eq("$id"))?.toConversation()

    override fun between(
        one: ActorId,
        other: ActorId,
    ) = all.first(eq("pair", pairOf(listOf(one, other))))?.toConversation()

    override fun begun(
        creator: ActorId,
        key: SenderKey,
    ) = all.first(eq("begun", "$creator $key"))?.let { group ->
        group.toConversation() to group.getList("askedFor", String::class.java).map(ActorId::parse).toSet()
    }

    override fun of(
        person: ActorId,
        page: PageRequest,
    ): Page<Conversation> {
        val found =
            all
                .find(and(eq("here", "$person"), page.after?.let(::olderThan) ?: empty()))
                .sort(descending("activeAt", "_id"))
                .limit(page.size.value + 1)
                .map { it.toConversation() }
                .toList()
        val items = found.take(page.size.value)
        val next = items.lastOrNull()?.takeIf { found.size > items.size }
        return Page(items, next?.let { Cursor("${it.activeAt.toEpochMilli()}_${it.id}") })
    }

    /** A cursor that this service never made leads to the end of the list. */
    private fun olderThan(cursor: Cursor): Bson {
        val at = Date(cursor.value.substringBefore('_').toLongOrNull() ?: 0)
        val id = cursor.value.substringAfter('_')
        return or(lt("activeAt", at), and(eq("activeAt", at), lt("_id", id)))
    }

    override fun allOf(person: ActorId) = all.find(eq("here", "$person")).map { it.toConversation() }.toList()

    override fun add(
        conversation: Conversation,
        begun: Pair<ActorId, SenderKey>?,
    ) {
        val document = Document("_id", "${conversation.id}")
        conversation.fields().forEach { (field, value) -> value?.let { document[field] = it } }
        if (!conversation.isGroup) document["pair"] = pairOf(conversation.members.map { it.id })
        begun?.let { (creator, key) ->
            document["begun"] = "$creator $key"
            document["askedFor"] = conversation.members.map { "${it.id}" } - "$creator"
        }
        all.add(document)
    }

    override fun save(conversation: Conversation) {
        val changes = conversation.fields().map { (field, value) -> value?.let { set(field, it) } ?: unset(field) }
        check(all.change(eq("${conversation.id}"), combine(changes))) { "The conversation does not exist" }
    }

    private fun Conversation.fields(): Map<String, Any?> =
        mapOf(
            "title" to title?.value,
            "members" to members.map { it.toDocument() },
            // What the list of somebody's conversations is found by.
            "here" to members.filter { it.here }.map { "${it.id}" },
            "last" to last,
            "moderated" to moderated,
            "activeAt" to Date.from(activeAt),
            "tellAt" to tellAt?.let(Date::from),
        )
}

private fun pairOf(people: List<ActorId>) = people.map { "$it" }.sorted().joinToString(" ")

private fun Member.toDocument() =
    Document("id", "$id")
        .append("name", person.name.value)
        .append("read", read)
        .append("from", from)
        .append("leftAt", leftAt?.let(Date::from))
        .append("waitingSince", waitingSince?.let(Date::from))
        .append("told", told)

private fun Document.toMember() =
    Member(
        Person(ActorId(uuid("id")), label("name")),
        read = getLong("read"),
        from = getLong("from"),
        leftAt = getDate("leftAt")?.toInstant(),
        waitingSince = getDate("waitingSince")?.toInstant(),
        told = getBoolean("told"),
    )

private fun Document.toConversation() =
    Conversation(
        ConversationId(uuid("_id")),
        getString("title")?.let { label("title") },
        getList("members", Document::class.java).map { it.toMember() },
        getLong("last"),
        getInteger("moderated"),
        getDate("activeAt").toInstant(),
    )

internal fun Document.label(field: String) = checkNotNull(Label.of(getString(field))) { "A stored name is not valid" }

/** Reads across tenants, and only where work waits. */
@Component
class MongoRounds(
    private val database: MongoDatabase,
) : Rounds {
    override fun toTell(now: Instant): List<Pair<TenantId, ConversationId>> =
        database
            .getCollection(CONVERSATIONS)
            .find(lte("tellAt", Date.from(now)))
            .projection(include(TENANT))
            .limit(AT_ONCE)
            .map { TenantId(it.uuid(TENANT)) to ConversationId(it.uuid("_id")) }
            .toList()

    private companion object {
        const val AT_ONCE = 500
    }
}
