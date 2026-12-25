package io.github.adrianrevilla009.vivara.chat.application

import io.github.adrianrevilla009.vivara.chat.domain.Conversation
import io.github.adrianrevilla009.vivara.chat.domain.ConversationId
import io.github.adrianrevilla009.vivara.chat.domain.Label
import io.github.adrianrevilla009.vivara.chat.domain.Member
import io.github.adrianrevilla009.vivara.chat.domain.Message
import io.github.adrianrevilla009.vivara.chat.domain.Person
import io.github.adrianrevilla009.vivara.chat.domain.Report
import io.github.adrianrevilla009.vivara.chat.domain.ReportId
import io.github.adrianrevilla009.vivara.chat.domain.SenderKey
import io.github.adrianrevilla009.vivara.chat.domain.Words
import io.github.adrianrevilla009.vivara.chat.domain.tellAt
import io.github.adrianrevilla009.vivara.platform.kernel.context.RequestContext
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.kernel.paging.Page
import io.github.adrianrevilla009.vivara.platform.kernel.paging.PageRequest
import java.time.Instant

/** Every port of the service for one tenant, in memory. */
class Memory(
    private val tenant: TenantId,
) : Work,
    Rounds,
    ChatEvents,
    ModerationLog {
    override fun <T : Any> run(
        tenant: TenantId,
        work: () -> T,
    ): T = work()

    val people = PeopleInMemory()
    val conversations = ConversationsInMemory()
    val messages = MessagesInMemory()
    val reports = ReportsInMemory()
    val told = mutableListOf<Pair<ActorId, String>>()
    val log = mutableListOf<String>()

    override fun toTell(now: Instant) =
        conversations.all.values
            .filter { one -> one.tellAt?.let { it <= now } ?: false }
            .map { tenant to it.id }

    override fun waiting(
        tenant: TenantId,
        conversation: Conversation,
        member: Member,
        from: Label,
        at: Instant,
    ) {
        told += member.id to "$from"
    }

    override fun read(
        context: RequestContext,
        reports: List<Report>,
    ) {
        log += "read ${reports.size}"
    }

    override fun decided(
        context: RequestContext,
        report: ReportId,
        hidden: Boolean,
    ) {
        log += "hidden $hidden"
    }
}

class PeopleInMemory : People {
    private data class Row(
        val name: Label? = null,
        val standing: Standing? = null,
        val here: Boolean = true,
        val notedAt: Instant? = null,
    )

    private val all = mutableMapOf<ActorId, Row>()

    override fun find(person: ActorId) = all[person]?.let { Known(it.name, it.standing, it.here) }

    override fun staff() =
        all.mapNotNull { (id, row) ->
            row.name?.takeIf { row.here && (row.standing ?: Standing.CLIENT) >= Standing.TEAM }?.let { Person(id, it) }
        }

    override fun introduce(
        person: Person,
        standing: Standing,
    ) {
        all[person.id] =
            (all[person.id] ?: Row()).let {
                it.copy(
                    name = person.name,
                    standing = if (it.notedAt == null) standing else it.standing,
                )
            }
    }

    override fun hold(people: Collection<ActorId>) = Unit

    override fun note(
        person: ActorId,
        here: Boolean,
        standing: Standing,
        at: Instant,
    ): Boolean {
        val known = all[person] ?: Row()
        if (known.notedAt != null && known.notedAt >= at) return false
        all[person] = known.copy(here = here, standing = standing, notedAt = at)
        return true
    }
}

class ConversationsInMemory : Conversations {
    val all = mutableMapOf<ConversationId, Conversation>()
    private val keys = mutableMapOf<Pair<ActorId, SenderKey>, Pair<ConversationId, Set<ActorId>>>()

    override fun find(id: ConversationId) = all[id]

    override fun between(
        one: ActorId,
        other: ActorId,
    ) = all.values.find { !it.isGroup && it.members.map(Member::id).toSet() == setOf(one, other) }

    override fun begun(
        creator: ActorId,
        key: SenderKey,
    ) = keys[creator to key]?.let { (id, asked) -> all.getValue(id) to asked }

    override fun of(
        person: ActorId,
        page: PageRequest,
    ) = Page(allOf(person).sortedByDescending { it.activeAt }, null)

    override fun allOf(person: ActorId) = all.values.filter { it.member(person) != null }

    override fun add(
        conversation: Conversation,
        begun: Pair<ActorId, SenderKey>?,
    ) {
        save(conversation)
        begun?.let { keys[it] = conversation.id to conversation.members.map(Member::id).toSet() - it.first }
    }

    override fun save(conversation: Conversation) {
        all[conversation.id] = conversation
    }
}

class MessagesInMemory : Messages {
    private val all = mutableMapOf<Pair<ConversationId, Long>, Pair<SenderKey, Message>>()

    override fun find(
        conversation: ConversationId,
        number: Long,
    ) = all[conversation to number]?.second

    override fun sent(
        conversation: ConversationId,
        author: ActorId,
        key: SenderKey,
    ) = all.entries
        .find { (at, one) -> at.first == conversation && one.first == key && one.second.author == author }
        ?.value
        ?.second

    override fun add(
        conversation: ConversationId,
        message: Message,
        key: SenderKey,
    ) {
        check(all.put(conversation to message.number, key to message) == null) { "The number is taken" }
    }

    private fun of(conversation: ConversationId) =
        all
            .filterKeys { it.first == conversation }
            .values
            .map { it.second }
            .sortedBy { it.number }

    override fun after(
        conversation: ConversationId,
        after: Long,
        limit: Int,
    ) = of(conversation).filter { it.number > after }.take(limit)

    override fun before(
        conversation: ConversationId,
        before: Long,
        from: Long,
        limit: Int,
    ) = of(conversation).filter { it.number in from..<before }.takeLast(limit)

    override fun countSince(
        author: ActorId,
        since: Instant,
    ) = all.values.count { (_, one) -> one.author == author && one.writtenAt > since }.toLong()

    override fun hide(
        conversation: ConversationId,
        number: Long,
    ) {
        all.computeIfPresent(conversation to number) { _, (key, one) -> key to one.copy(text = null) }
    }
}

class ReportsInMemory : Reports {
    private data class Row(
        val id: ReportId,
        val reasons: Map<ActorId, Words> = emptyMap(),
        val hidden: Boolean? = null,
    )

    private val all = linkedMapOf<Pair<ConversationId, Long>, Row>()

    override fun add(report: NewReport) {
        val message = report.conversation to report.number
        val row = all[message] ?: Row(report.id)
        all[message] = row.copy(reasons = row.reasons + (report.reporter to report.reason))
    }

    override fun countOpenOf(reporter: ActorId) = all.values.count { it.hidden == null && reporter in it.reasons }

    override fun open(limit: Int) = every().filter { it.hidden == null }

    private fun every() =
        all.map { (at, row) ->
            ReportedMessage(row.id, at.first, at.second, row.reasons.values.toList(), row.hidden)
        }

    override fun find(id: ReportId) = every().find { it.id == id }

    override fun decide(
        id: ReportId,
        hidden: Boolean,
        by: ActorId,
        at: Instant,
    ) = all.replaceAll { _, row -> if (row.id == id) row.copy(hidden = hidden) else row }
}
