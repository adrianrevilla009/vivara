package io.github.adrianrevilla009.vivara.chat.adapters.outbound

import com.mongodb.client.model.Filters.eq
import io.github.adrianrevilla009.vivara.chat.application.ChatEvents
import io.github.adrianrevilla009.vivara.chat.application.ModerationLog
import io.github.adrianrevilla009.vivara.chat.domain.Conversation
import io.github.adrianrevilla009.vivara.chat.domain.Label
import io.github.adrianrevilla009.vivara.chat.domain.Member
import io.github.adrianrevilla009.vivara.chat.domain.Report
import io.github.adrianrevilla009.vivara.chat.domain.ReportId
import io.github.adrianrevilla009.vivara.platform.audit.AuditCategory
import io.github.adrianrevilla009.vivara.platform.audit.AuditRecord
import io.github.adrianrevilla009.vivara.platform.audit.AuditTrail
import io.github.adrianrevilla009.vivara.platform.kernel.context.RequestContext
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.kernel.id.UuidV7
import io.github.adrianrevilla009.vivara.platform.kernel.time.TimeSource
import io.github.adrianrevilla009.vivara.platform.messaging.AvroEventCodec
import io.opentelemetry.api.trace.Span
import org.apache.avro.generic.GenericRecordBuilder
import org.bson.Document
import org.bson.types.Binary
import org.springframework.stereotype.Component
import java.time.Instant
import java.util.UUID

/**
 * Like the outbox of the services on PostgreSQL: an event is written in the transaction of its change and removed at
 * once. Debezium reads the insert from the log of MongoDB, so the collection stays empty.
 */
@Component
class MongoOutbox(
    private val documents: TenantDocuments,
) {
    @Suppress("LongParameterList") // the columns of an outbox
    fun append(
        id: UUID,
        stream: String,
        key: String,
        type: String,
        payload: ByteArray,
    ) {
        val outbox = documents.collection(OUTBOX)
        outbox.add(
            Document("_id", "$id")
                .append("aggregatetype", stream)
                .append("aggregateid", key)
                .append("type", type)
                .append("payload", Binary(payload))
                .append("traceparent", traceparent()),
        )
        outbox.remove(eq("$id"))
    }

    private fun traceparent(): String? =
        Span
            .current()
            .spanContext
            .takeIf { it.isValid }
            ?.let { "00-${it.traceId}-${it.spanId}-${it.traceFlags.asHex()}" }
}

/** Publishes to `vivara.chat.conversation.v1`, keyed by conversation. */
@Component
class OutboxChatEvents(
    private val outbox: MongoOutbox,
) : ChatEvents {
    private val codec = AvroEventCodec.load("events/messages-waiting/v1")

    override fun waiting(
        tenant: TenantId,
        conversation: Conversation,
        member: Member,
        from: Label,
        at: Instant,
    ) {
        val event =
            GenericRecordBuilder(codec.schema)
                .set("conversationId", "${conversation.id}")
                .set("personId", "${member.id}")
                .set("number", conversation.last)
                .set("from", from.value)
                .set("occurredAt", at.toEpochMilli())
                .build()
        val id = UuidV7.generate()
        outbox.append(id, "chat.conversation.v1", "${conversation.id}", "MessagesWaiting", codec.encode(event))
    }
}

@Component
class OutboxModerationLog(
    outbox: MongoOutbox,
    time: TimeSource,
) : ModerationLog {
    private val trail = AuditTrail(time) { outbox.append(it.id, it.stream, it.key, it.type, it.payload) }

    override fun read(
        context: RequestContext,
        reports: List<Report>,
    ) = reports.forEach { record(context, "report.read", it.id, emptyMap(), AuditCategory.ACCESS) }

    override fun decided(
        context: RequestContext,
        report: ReportId,
        hidden: Boolean,
    ) = record(context, "report.decided", report, mapOf("hidden" to "$hidden"), AuditCategory.CHANGE)

    private fun record(
        context: RequestContext,
        action: String,
        report: ReportId,
        details: Map<String, String>,
        category: AuditCategory,
    ) = trail.record(
        AuditRecord(context.tenantId, context.actor, action, "report", "$report", details, category),
    )
}
