package io.github.adrianrevilla009.vivara.chat.application

import io.github.adrianrevilla009.vivara.chat.domain.Conversation
import io.github.adrianrevilla009.vivara.chat.domain.ConversationId
import io.github.adrianrevilla009.vivara.chat.domain.Label
import io.github.adrianrevilla009.vivara.chat.domain.Message
import io.github.adrianrevilla009.vivara.chat.domain.SenderKey
import io.github.adrianrevilla009.vivara.chat.domain.Words
import io.github.adrianrevilla009.vivara.chat.domain.tell
import io.github.adrianrevilla009.vivara.platform.kernel.Outcome
import io.github.adrianrevilla009.vivara.platform.kernel.context.RequestContext
import io.github.adrianrevilla009.vivara.platform.kernel.flatMap
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.kernel.map
import io.github.adrianrevilla009.vivara.platform.kernel.paging.Page
import io.github.adrianrevilla009.vivara.platform.kernel.paging.PageRequest
import io.github.adrianrevilla009.vivara.platform.kernel.time.TimeSource
import java.time.Duration

/** Members of a conversation write, and read what the others wrote. */
class Converse(
    private val work: Work,
    private val people: People,
    private val conversations: Conversations,
    private val messages: Messages,
    private val time: TimeSource,
) {
    fun mine(
        context: RequestContext,
        page: PageRequest,
    ): Page<Conversation> = work.run(context.tenantId) { conversations.of(context.person, page) }

    fun find(
        context: RequestContext,
        id: ConversationId,
    ): Outcome<Refusal, Conversation> = work.run(context.tenantId) { conversations.asMember(people, context, id) }

    /** What came after a message, or the last ones before one; nobody sees what is older than their membership. */
    fun read(
        context: RequestContext,
        id: ConversationId,
        part: Part,
        limit: Int,
    ): Outcome<Refusal, List<Message>> =
        work.run(context.tenantId) {
            conversations.asMember(people, context, id).map {
                val from = checkNotNull(it.member(context.person)).from
                when (part) {
                    is Part.After -> messages.after(id, maxOf(part.number, from - 1), limit)
                    is Part.Before -> messages.before(id, part.number, from, limit)
                }
            }
        }

    /** Sending it again with the same key answers with the message that is there already. */
    fun write(
        context: RequestContext,
        id: ConversationId,
        key: SenderKey,
        text: Words,
    ): Outcome<Refusal, Message> =
        work.run(context.tenantId) {
            conversations.asMember(people, context, id).flatMap { conversation ->
                val sent = messages.sent(id, context.person, key)
                when {
                    sent == null -> add(context, conversation, key, text)
                    sent.text == null || sent.text == text -> Outcome.success(sent)
                    else -> refused(Refusal.KEY_REUSED)
                }
            }
        }

    private fun add(
        context: RequestContext,
        conversation: Conversation,
        key: SenderKey,
        text: Words,
    ): Outcome<Refusal, Message> {
        val now = time.now()
        return when {
            !mayWrite(context, conversation) -> {
                refused(Refusal.NOT_ALLOWED)
            }

            messages.countSince(context.person, now - A_WHILE) >= MOST_IN_A_WHILE -> {
                refused(Refusal.TOO_FAST)
            }

            else -> {
                conversation.written(context.person, now).asRefusal().map { next ->
                    val message = Message(next.last, context.person, text, now)
                    messages.add(conversation.id, message, key)
                    conversations.save(next)
                    message
                }
            }
        }
    }

    /** Between two people one has to be staff, also when that changed after they had begun. */
    private fun mayWrite(
        context: RequestContext,
        conversation: Conversation,
    ) = conversation.isGroup || people.mayNow(context, Standing.TEAM) ||
        conversation.members.any { it.id != context.person && people.find(it.id).isStaff }

    fun mark(
        context: RequestContext,
        id: ConversationId,
        number: Long,
    ): Outcome<Refusal, Unit> =
        work.run(context.tenantId) {
            conversations.asMember(people, context, id).map {
                val next = it.read(context.person, number)
                if (next != it) conversations.save(next)
            }
        }

    companion object {
        val A_WHILE: Duration = Duration.ofMinutes(1)
        const val MOST_IN_A_WHILE = 30
    }
}

/** Which messages somebody wants to read. */
sealed interface Part {
    /** The first ones after [number]. */
    data class After(
        val number: Long,
    ) : Part

    /** The last ones before [number]. */
    data class Before(
        val number: Long = Long.MAX_VALUE,
    ) : Part
}

/** For everybody else it does not exist, nor for who has left the tenant and still has a token. */
internal fun Conversations.asMember(
    people: People,
    context: RequestContext,
    id: ConversationId,
): Outcome<Refusal, Conversation> =
    find(id)
        ?.takeIf { it.member(context.person) != null && !people.hasLeft(context.person) }
        ?.let { Outcome.success(it) }
        ?: refused(Refusal.NOT_FOUND)

/** Tells people once that messages wait for them, unless they read them within a moment. */
class TellWhoWaits(
    private val work: Work,
    private val rounds: Rounds,
    private val conversations: Conversations,
    private val messages: Messages,
    private val events: ChatEvents,
    private val time: TimeSource,
) {
    fun tell() = rounds.toTell(time.now()).forEach { (tenant, id) -> work.run(tenant) { tell(tenant, id) } }

    private fun tell(
        tenant: TenantId,
        id: ConversationId,
    ) {
        val now = time.now()
        val conversation = conversations.find(id)
        val (waiting, next) = conversation?.tell(now) ?: return
        if (waiting.isNotEmpty()) {
            conversations.save(next)
            val from = from(conversation)
            waiting.forEach { events.waiting(tenant, conversation, it, from, now) }
        }
    }

    private fun from(conversation: Conversation): Label {
        val author = messages.find(conversation.id, conversation.last)?.author
        return checkNotNull(conversation.title ?: author?.let(conversation::nameOf)) { "Nobody wrote what waits" }
    }
}
