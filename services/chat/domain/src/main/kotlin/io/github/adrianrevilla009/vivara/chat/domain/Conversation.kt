package io.github.adrianrevilla009.vivara.chat.domain

import io.github.adrianrevilla009.vivara.platform.kernel.Outcome
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import java.time.Instant

/** Somebody who writes and reads here. Whoever left stays in the list, because their messages do. */
data class Member(
    val person: Person,
    /** The last message they have read. */
    val read: Long = 0,
    /** Later members see nothing that was written before they came. */
    val from: Long = 1,
    /** Null while they are here. */
    val leftAt: Instant? = null,
    /** Since when a message waits that they were not told about. */
    val waitingSince: Instant? = null,
    /** They were told that messages wait, and have not read them yet. */
    val told: Boolean = false,
) {
    val id: ActorId get() = person.id

    val here: Boolean get() = leftAt == null

    internal fun readsTo(
        number: Long,
        last: Long,
    ) = when {
        number <= read -> this
        number < last -> copy(read = number)
        else -> copy(read = number, waitingSince = null, told = false)
    }

    internal fun hears(
        author: ActorId,
        number: Long,
        at: Instant,
    ) = when {
        id == author -> readsTo(number, number)
        !here || told || waitingSince != null -> this
        else -> copy(waitingSince = at)
    }

    internal fun toldNow() = copy(waitingSince = null, told = true)

    internal fun left(at: Instant) = copy(leftAt = leftAt ?: at, waitingSince = null, told = false)
}

enum class ConversationRefusal {
    /** A pair stays a pair. */
    NOT_A_GROUP,
    FULL,

    /** Everybody else has left. */
    NOBODY_THERE,
}

/** People write to each other, two of them or a group with a title. Messages are numbered from 1 without gaps. */
data class Conversation(
    val id: ConversationId,
    val title: Label?,
    val members: List<Member>,
    val last: Long,
    /** How often an older message was hidden, so that readers know that what they have is not right any more. */
    val moderated: Int,
    val activeAt: Instant,
) {
    init {
        require(members.map { it.id }.toSet().size == members.size) { "Everybody is here once" }
        require(title != null || members.size == PAIR) { "Without a title there are two" }
    }

    val isGroup get() = title != null

    /** The member, if they are still here. */
    fun member(person: ActorId): Member? = members.find { it.id == person && it.here }

    fun nameOf(person: ActorId): Label? = members.find { it.id == person }?.person?.name

    fun unread(person: ActorId): Long = member(person)?.let { maxOf(0, last - maxOf(it.read, it.from - 1)) } ?: 0

    /** [author] writes the next message: they have read it, and it waits for everybody else. */
    fun written(
        author: ActorId,
        at: Instant,
    ): Outcome<ConversationRefusal, Conversation> =
        if (members.none { it.here && it.id != author }) {
            Outcome.failure(ConversationRefusal.NOBODY_THERE)
        } else {
            Outcome.success(copy(last = last + 1, activeAt = at).change { it.hears(author, last + 1, at) })
        }

    /** Marks only move forward, and not further than there are messages. */
    fun read(
        person: ActorId,
        number: Long,
    ): Conversation = change { if (it.id == person) it.readsTo(minOf(number, last), last) else it }

    /** The same when they are here already. Somebody who comes back sees nothing of the time in between. */
    fun add(person: Person): Outcome<ConversationRefusal, Conversation> =
        when {
            !isGroup -> {
                Outcome.failure(ConversationRefusal.NOT_A_GROUP)
            }

            member(person.id) != null -> {
                Outcome.success(this)
            }

            members.count { it.here } >= MOST_MEMBERS -> {
                Outcome.failure(ConversationRefusal.FULL)
            }

            else -> {
                Outcome.success(
                    copy(
                        members =
                            members.filter { it.id != person.id } + Member(person, last, last + 1),
                    ),
                )
            }
        }

    fun remove(
        person: ActorId,
        at: Instant,
    ): Outcome<ConversationRefusal, Conversation> =
        if (isGroup) Outcome.success(without(person, at)) else Outcome.failure(ConversationRefusal.NOT_A_GROUP)

    /** [person] left the tenant, or this group. */
    fun without(
        person: ActorId,
        at: Instant,
    ): Conversation = change { if (it.id == person) it.left(at) else it }

    /** Two who write again after one of them was away. They were both here before, so they see everything. */
    fun again(people: List<Person>): Conversation =
        change { known -> people.find { it.id == known.id }?.let { known.copy(person = it, leftAt = null) } ?: known }

    private fun change(how: (Member) -> Member) = copy(members = members.map(how))

    companion object {
        const val MOST_MEMBERS = 50
        private const val PAIR = 2

        fun begin(
            id: ConversationId,
            title: Label?,
            people: List<Person>,
            at: Instant,
        ) = Conversation(id, title, people.map { Member(it) }, last = 0, moderated = 0, activeAt = at)
    }
}

fun Conversation.hasLeft(person: ActorId) = members.any { it.id == person && !it.here }

/** [text] is null when who moderates has hidden it. */
data class Message(
    val number: Long,
    val author: ActorId,
    val text: Words?,
    val writtenAt: Instant,
)

/** Members found a message wrong. Who they were stays between them and the service. */
data class Report(
    val id: ReportId,
    val conversation: ConversationId,
    val message: Message,
    val author: Label,
    val reasons: List<Words>,
)
