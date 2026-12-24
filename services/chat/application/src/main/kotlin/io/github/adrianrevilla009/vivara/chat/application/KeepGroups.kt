package io.github.adrianrevilla009.vivara.chat.application

import io.github.adrianrevilla009.vivara.chat.domain.Conversation
import io.github.adrianrevilla009.vivara.chat.domain.ConversationId
import io.github.adrianrevilla009.vivara.chat.domain.Label
import io.github.adrianrevilla009.vivara.chat.domain.Person
import io.github.adrianrevilla009.vivara.chat.domain.SenderKey
import io.github.adrianrevilla009.vivara.chat.domain.hasLeft
import io.github.adrianrevilla009.vivara.platform.kernel.Outcome
import io.github.adrianrevilla009.vivara.platform.kernel.context.RequestContext
import io.github.adrianrevilla009.vivara.platform.kernel.flatMap
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.UuidV7
import io.github.adrianrevilla009.vivara.platform.kernel.map
import io.github.adrianrevilla009.vivara.platform.kernel.time.TimeSource

/** Staff bring people together in groups. */
class KeepGroups(
    private val work: Work,
    private val people: People,
    private val conversations: Conversations,
    private val time: TimeSource,
) {
    private val ids = UuidV7(time)

    /** The same key again is the same group. */
    fun begin(
        context: RequestContext,
        key: SenderKey,
        me: Label,
        title: Label,
        others: List<Person>,
    ): Outcome<Refusal, ConversationId> =
        work.run(context.tenantId) {
            people.ifMayNow(context, Standing.TEAM) {
                val (before, asked) = conversations.begun(context.person, key) ?: (null to emptySet())
                val all = others.map { it.id }
                when {
                    before != null && before.title == title && asked == all.toSet() -> Outcome.success(before.id)
                    before != null -> refused(Refusal.KEY_REUSED)
                    all.any { it == context.person || people.hasLeft(it) } -> refused(Refusal.NOT_A_MEMBER)
                    else -> Outcome.success(group(title, listOf(people.introduced(context, me)) + others.known(), key))
                }
            }
        }

    /** How somebody introduced themselves counts more than what others call them. */
    private fun List<Person>.known() = map { Person(it.id, people.find(it.id)?.name ?: it.name) }

    private fun group(
        title: Label,
        all: List<Person>,
        key: SenderKey,
    ): ConversationId {
        people.hold(all.map { it.id })
        val group = Conversation.begin(ConversationId(ids.next()), title, all, time.now())
        conversations.add(group, begun = all.first().id to key)
        return group.id
    }

    fun add(
        context: RequestContext,
        id: ConversationId,
        person: ActorId,
        name: Label?,
    ): Outcome<Refusal, Unit> =
        change(context, id) { group ->
            people.ifMayNow(context, Standing.TEAM) {
                val called = people.find(person)?.name ?: name
                when {
                    people.hasLeft(person) -> refused(Refusal.NOT_A_MEMBER)
                    called == null -> refused(Refusal.NO_NAME)
                    else -> group.add(Person(person, called)).asRefusal().also { people.hold(listOf(person)) }
                }
            }
        }

    /** Everybody can leave, also when they already did; removing others is for staff. */
    fun remove(
        context: RequestContext,
        id: ConversationId,
        person: ActorId,
    ): Outcome<Refusal, Unit> =
        change(context, id, orGone = person == context.person) {
            if (person == context.person || people.mayNow(context, Standing.TEAM)) {
                it.remove(person, time.now()).asRefusal()
            } else {
                refused(Refusal.NOT_ALLOWED)
            }
        }

    private fun change(
        context: RequestContext,
        id: ConversationId,
        orGone: Boolean = false,
        how: (Conversation) -> Outcome<Refusal, Conversation>,
    ): Outcome<Refusal, Unit> =
        work.run(context.tenantId) {
            if (orGone && conversations.find(id)?.hasLeft(context.person) == true) {
                Outcome.success(Unit)
            } else {
                conversations.asMember(people, context, id).flatMap { before ->
                    how(before).map { if (it != before) conversations.save(it) }
                }
            }
        }
}
