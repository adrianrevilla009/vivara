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
import io.github.adrianrevilla009.vivara.platform.kernel.context.RequestContext
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.kernel.paging.Page
import io.github.adrianrevilla009.vivara.platform.kernel.paging.PageRequest
import java.time.Instant

/**
 * Runs work in one transaction that sees the documents of one tenant. When two transactions change the same
 * document, the work of one runs again from its beginning: do nothing in it that cannot be undone.
 */
interface Work {
    fun <T : Any> run(
        tenant: TenantId,
        work: () -> T,
    ): T
}

/** What somebody may do here; each may do what the ones before may. */
enum class Standing {
    CLIENT,

    /** Works here: may write to everybody. */
    TEAM,

    /** Also decides about reported messages. */
    MODERATOR,
}

/** What this service knows about somebody. Null means that nobody said it yet. */
data class Known(
    val name: Label?,
    val standing: Standing?,
    val here: Boolean,
)

interface People {
    fun find(person: ActorId): Known?

    /** Staff who introduced themselves and are still here, by name. */
    fun staff(): List<Person>

    /** What [note] said counts more: a token can be older than the news that they left. */
    fun introduce(
        person: Person,
        standing: Standing,
    )

    /**
     * Makes this transaction run again when one of them leaves meanwhile, and the other way round. Whoever puts
     * somebody into a conversation calls it: otherwise they could leave the tenant and stay in there.
     */
    fun hold(people: Collection<ActorId>)

    /** False when newer news is known already. */
    fun note(
        person: ActorId,
        here: Boolean,
        standing: Standing,
        at: Instant,
    ): Boolean
}

interface Conversations {
    fun find(id: ConversationId): Conversation?

    /** The one of two people. */
    fun between(
        one: ActorId,
        other: ActorId,
    ): Conversation?

    /** The group that [creator] began with this [key], and whom they had asked for then. */
    fun begun(
        creator: ActorId,
        key: SenderKey,
    ): Pair<Conversation, Set<ActorId>>?

    /** Those [person] is in, the latest first. */
    fun of(
        person: ActorId,
        page: PageRequest,
    ): Page<Conversation>

    fun allOf(person: ActorId): List<Conversation>

    fun add(
        conversation: Conversation,
        begun: Pair<ActorId, SenderKey>?,
    )

    fun save(conversation: Conversation)
}

interface Messages {
    fun find(
        conversation: ConversationId,
        number: Long,
    ): Message?

    /** What [author] wrote with this [key]. */
    fun sent(
        conversation: ConversationId,
        author: ActorId,
        key: SenderKey,
    ): Message?

    fun add(
        conversation: ConversationId,
        message: Message,
        key: SenderKey,
    )

    /** The first [limit] with a number above [after], in order. */
    fun after(
        conversation: ConversationId,
        after: Long,
        limit: Int,
    ): List<Message>

    /** The last [limit] with a number from [from] and below [before], in order. */
    fun before(
        conversation: ConversationId,
        before: Long,
        from: Long,
        limit: Int,
    ): List<Message>

    fun countSince(
        author: ActorId,
        since: Instant,
    ): Long

    fun hide(
        conversation: ConversationId,
        number: Long,
    )
}

interface Reports {
    /** One reason for each reporter; the newest counts. A message about which was decided stays decided. */
    fun add(report: NewReport)

    /** How many wait for a decision that this person made. */
    fun countOpenOf(reporter: ActorId): Int

    /** Without a decision, the oldest first. */
    fun open(limit: Int): List<ReportedMessage>

    fun find(id: ReportId): ReportedMessage?

    fun decide(
        id: ReportId,
        hidden: Boolean,
        by: ActorId,
        at: Instant,
    )
}

/** [reporter] finds a message wrong. [id] counts for the first report of a message. */
data class NewReport(
    val id: ReportId,
    val conversation: ConversationId,
    val number: Long,
    val reporter: ActorId,
    val reason: Words,
    val at: Instant,
)

data class ReportedMessage(
    val id: ReportId,
    val conversation: ConversationId,
    val number: Long,
    val reasons: List<Words>,
    /** What was decided; null while it is open. */
    val hidden: Boolean? = null,
)

/** Finds work across tenants for the scheduler, and says nothing but where it is. */
fun interface Rounds {
    fun toTell(now: Instant): List<Pair<TenantId, ConversationId>>
}

fun interface ChatEvents {
    /** Messages wait for [member]. */
    fun waiting(
        tenant: TenantId,
        conversation: Conversation,
        member: Member,
        from: Label,
        at: Instant,
    )
}

/** What who moderates did, for the audit trail. */
interface ModerationLog {
    fun read(
        context: RequestContext,
        reports: List<Report>,
    )

    fun decided(
        context: RequestContext,
        report: ReportId,
        hidden: Boolean,
    )
}
