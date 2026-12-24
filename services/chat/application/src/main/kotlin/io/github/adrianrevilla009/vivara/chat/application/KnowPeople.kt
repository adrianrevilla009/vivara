package io.github.adrianrevilla009.vivara.chat.application

import io.github.adrianrevilla009.vivara.chat.domain.Conversation
import io.github.adrianrevilla009.vivara.chat.domain.ConversationId
import io.github.adrianrevilla009.vivara.chat.domain.Label
import io.github.adrianrevilla009.vivara.chat.domain.Person
import io.github.adrianrevilla009.vivara.platform.kernel.Outcome
import io.github.adrianrevilla009.vivara.platform.kernel.context.RequestContext
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.kernel.id.UuidV7
import io.github.adrianrevilla009.vivara.platform.kernel.time.TimeSource
import java.time.Instant

/** Who can be written to, and the conversations between two. */
class KnowPeople(
    private val work: Work,
    private val people: People,
    private val conversations: Conversations,
    private val time: TimeSource,
) {
    private val ids = UuidV7(time)

    /** From now on others see the caller, if the caller is staff. */
    fun introduce(
        context: RequestContext,
        me: Label,
    ) = work.run(context.tenantId) {
        people.introduced(context, me)
        Unit
    }

    fun staff(context: RequestContext): List<Person> =
        work.run(context.tenantId) {
            if (people.hasLeft(context.person)) emptyList() else people.staff().filter { it.id != context.person }
        }

    /** There is one conversation for every two people, whoever begins it. */
    fun writeTo(
        context: RequestContext,
        me: Label,
        other: ActorId,
        name: Label?,
    ): Outcome<Refusal, ConversationId> =
        work.run(context.tenantId) {
            val known = people.find(other)
            when {
                people.hasLeft(context.person) -> refused(Refusal.NOT_ALLOWED)
                other == context.person || known?.here == false -> refused(Refusal.NOT_A_MEMBER)
                !people.mayNow(context, Standing.TEAM) && !known.isStaff -> refused(Refusal.NOT_FOUND)
                else -> pair(people.introduced(context, me), other, known?.name ?: name)
            }
        }

    private fun pair(
        me: Person,
        other: ActorId,
        name: Label?,
    ): Outcome<Refusal, ConversationId> {
        val before = conversations.between(me.id, other)
        val called = name ?: before?.nameOf(other) ?: return refused(Refusal.NO_NAME)
        val both = listOf(me, Person(other, called))
        people.hold(both.map { it.id })
        val now = before?.again(both) ?: Conversation.begin(ConversationId(ids.next()), title = null, both, time.now())
        when (before) {
            null -> conversations.add(now, begun = null)
            now -> Unit
            else -> conversations.save(now)
        }
        return Outcome.success(now.id)
    }

    /** Somebody came to the tenant, left it or got another role. Older news than what is known changes nothing. */
    fun follow(
        tenant: TenantId,
        person: ActorId,
        here: Boolean,
        standing: Standing,
        at: Instant,
    ) {
        work.run(tenant) {
            if (people.note(person, here, standing, at) && !here) {
                conversations.allOf(person).forEach { conversations.save(it.without(person, time.now())) }
            }
        }
    }
}

internal val Known?.isStaff get() = (this?.standing ?: Standing.CLIENT) >= Standing.TEAM

internal fun People.hasLeft(person: ActorId) = find(person)?.here == false

/** Whoever writes to others is known from then on. */
internal fun People.introduced(
    context: RequestContext,
    me: Label,
) = Person(context.person, me).also { introduce(it, context.standing) }
