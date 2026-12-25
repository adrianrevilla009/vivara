package io.github.adrianrevilla009.vivara.chat.adapters.outbound

import com.mongodb.client.model.Filters.and
import com.mongodb.client.model.Filters.eq
import com.mongodb.client.model.Filters.exists
import com.mongodb.client.model.Filters.gt
import com.mongodb.client.model.Filters.gte
import com.mongodb.client.model.Filters.lt
import com.mongodb.client.model.Sorts.ascending
import com.mongodb.client.model.Sorts.descending
import com.mongodb.client.model.Updates.combine
import com.mongodb.client.model.Updates.set
import com.mongodb.client.model.Updates.setOnInsert
import io.github.adrianrevilla009.vivara.chat.application.Messages
import io.github.adrianrevilla009.vivara.chat.application.NewReport
import io.github.adrianrevilla009.vivara.chat.application.ReportedMessage
import io.github.adrianrevilla009.vivara.chat.application.Reports
import io.github.adrianrevilla009.vivara.chat.domain.ConversationId
import io.github.adrianrevilla009.vivara.chat.domain.Message
import io.github.adrianrevilla009.vivara.chat.domain.ReportId
import io.github.adrianrevilla009.vivara.chat.domain.SenderKey
import io.github.adrianrevilla009.vivara.chat.domain.Words
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import org.bson.Document
import org.bson.conversions.Bson
import org.springframework.stereotype.Component
import java.time.Instant
import java.util.Date

@Component
class MongoMessages(
    private val documents: TenantDocuments,
) : Messages {
    private val all get() = documents.collection(MESSAGES)

    private fun at(
        conversation: ConversationId,
        number: Long,
    ) = and(eq("conversation", "$conversation"), eq("number", number))

    override fun find(
        conversation: ConversationId,
        number: Long,
    ) = all.first(at(conversation, number))?.toMessage()

    override fun sent(
        conversation: ConversationId,
        author: ActorId,
        key: SenderKey,
    ) = all.first(and(eq("conversation", "$conversation"), eq("author", "$author"), eq("key", "$key")))?.toMessage()

    override fun add(
        conversation: ConversationId,
        message: Message,
        key: SenderKey,
    ) = all.add(
        Document("conversation", "$conversation")
            .append("number", message.number)
            .append("author", "${message.author}")
            .append("key", "$key")
            .append("text", message.text?.value)
            .append("writtenAt", Date.from(message.writtenAt)),
    )

    override fun after(
        conversation: ConversationId,
        after: Long,
        limit: Int,
    ) = all
        .find(and(eq("conversation", "$conversation"), gt("number", after)))
        .sort(ascending("number"))
        .limit(limit)
        .map { it.toMessage() }
        .toList()

    override fun before(
        conversation: ConversationId,
        before: Long,
        from: Long,
        limit: Int,
    ) = all
        .find(and(eq("conversation", "$conversation"), lt("number", before), gte("number", from)))
        .sort(descending("number"))
        .limit(limit)
        .map { it.toMessage() }
        .toList()
        .reversed()

    override fun countSince(
        author: ActorId,
        since: Instant,
    ) = all.count(and(eq("author", "$author"), gt("writtenAt", Date.from(since))))

    /** The words stay for who has to look into it later; nobody gets them from this service any more. */
    override fun hide(
        conversation: ConversationId,
        number: Long,
    ) {
        all.change(at(conversation, number), set("hidden", true))
    }

    private fun Document.toMessage() =
        Message(
            getLong("number"),
            ActorId(uuid("author")),
            if (getBoolean("hidden", false)) null else Words.message(getString("text")),
            getDate("writtenAt").toInstant(),
        )
}

@Component
class MongoReports(
    private val documents: TenantDocuments,
) : Reports {
    private val all get() = documents.collection(REPORTS)

    override fun add(report: NewReport) {
        val message = and(eq("conversation", "${report.conversation}"), eq("number", report.number))
        val first = combine(setOnInsert("_id", "${report.id}"), setOnInsert("reportedAt", Date.from(report.at)))
        val reason = set("reasons.${report.reporter}", report.reason.value)
        all.change(message, combine(first, reason), orAdd = true)
    }

    override fun countOpenOf(reporter: ActorId) = all.count(and(OPEN, exists("reasons.$reporter"))).toInt()

    override fun open(limit: Int) =
        all
            .find(OPEN)
            .sort(ascending("reportedAt"))
            .limit(limit)
            .map { it.toReport() }
            .toList()

    override fun find(id: ReportId) = all.first(eq("$id"))?.toReport()

    override fun decide(
        id: ReportId,
        hidden: Boolean,
        by: ActorId,
        at: Instant,
    ) {
        val decision = Document("hidden", hidden).append("by", "$by").append("at", Date.from(at))
        all.change(eq("$id"), set("decision", decision))
    }

    private fun Document.toReport() =
        ReportedMessage(
            ReportId(uuid("_id")),
            ConversationId(uuid("conversation")),
            getLong("number"),
            get("reasons", Document::class.java).values.mapNotNull { Words.reason("$it") },
            get("decision", Document::class.java)?.getBoolean("hidden"),
        )

    private companion object {
        val OPEN: Bson = exists("decision", false)
    }
}
