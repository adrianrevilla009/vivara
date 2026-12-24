package io.github.adrianrevilla009.vivara.chat.adapters.inbound

import io.github.adrianrevilla009.vivara.chat.domain.Conversation
import io.github.adrianrevilla009.vivara.chat.domain.Label
import io.github.adrianrevilla009.vivara.chat.domain.Member
import io.github.adrianrevilla009.vivara.chat.domain.Message
import io.github.adrianrevilla009.vivara.chat.domain.Person
import io.github.adrianrevilla009.vivara.chat.domain.Report
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.security.SignedInPerson
import java.time.Instant
import java.util.UUID

data class ItemsBody<T>(
    val items: List<T>,
)

data class PageBody<T>(
    val items: List<T>,
    val next: String?,
)

data class ReferenceBody(
    val id: UUID,
)

data class PersonBody(
    val personId: UUID?,
    val name: String?,
)

data class WriteToRequest(
    val name: String?,
)

data class NewGroupRequest(
    val title: String?,
    val members: List<PersonBody>?,
)

data class MemberBody(
    val personId: UUID,
    val name: String,
    val read: Long,
    val here: Boolean,
)

data class ConversationBody(
    val id: UUID,
    val title: String?,
    val members: List<MemberBody>,
    val last: Long,
    val moderated: Int,
    val activeAt: Instant,
    val unread: Long,
)

data class NewMessageRequest(
    val text: String?,
)

data class MessageBody(
    val number: Long,
    val authorId: UUID,
    val text: String?,
    val writtenAt: Instant,
)

data class MarkRequest(
    val number: Long?,
)

data class ReportRequest(
    val reason: String?,
)

data class ReportBody(
    val id: UUID,
    val author: String,
    val text: String,
    val writtenAt: Instant,
    val reasons: List<String>,
)

data class DecisionRequest(
    val hide: Boolean?,
)

/** What the token calls the person; the address when it has no name. */
internal fun SignedInPerson.label(): Label =
    listOfNotNull(name, email)
        .firstNotNullOfOrNull { Label.of(it.take(Label.MAX_LENGTH)) }
        .orWrong("", "needs a name in the access token")

internal fun WriteToRequest.label(): Label? = name?.let { Label.of(it).orWrong("/name") }

internal fun NewGroupRequest.people(): List<Person> {
    val people =
        members.orWrong("/members").mapIndexed { index, one ->
            Person(
                ActorId(one.personId.orWrong("/members/$index/personId")),
                one.name?.let(Label::of).orWrong("/members/$index/name"),
            )
        }
    if (people.size !in 1..<Conversation.MOST_MEMBERS) throw violation("/members", "needs 1 to 49 people")
    if (people.distinctBy { it.id }.size < people.size) throw violation("/members", "names somebody twice")
    return people
}

internal fun Person.toBody() = PersonBody(id.value, name.value)

internal fun Conversation.toBody(reader: ActorId) =
    ConversationBody(
        id = id.value,
        title = title?.value,
        members = members.map { it.toBody() },
        last = last,
        moderated = moderated,
        activeAt = activeAt,
        unread = unread(reader),
    )

private fun Member.toBody() = MemberBody(id.value, person.name.value, read, here)

internal fun Message.toBody() = MessageBody(number, author.value, text?.value, writtenAt)

internal fun Report.toBody() =
    ReportBody(id.value, author.value, message.text?.value.orEmpty(), message.writtenAt, reasons.map { it.value })
