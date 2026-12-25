package io.github.adrianrevilla009.vivara.platform.audit

import io.github.adrianrevilla009.vivara.platform.kernel.context.Actor
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.kernel.id.UuidV7
import io.github.adrianrevilla009.vivara.platform.kernel.time.TimeSource
import org.apache.avro.Schema
import org.apache.avro.generic.GenericData
import org.apache.avro.generic.GenericRecord
import org.apache.avro.generic.GenericRecordBuilder
import org.apache.avro.message.BinaryMessageEncoder
import java.util.UUID

enum class AuditCategory {
    /** Something was changed. */
    CHANGE,

    /** Something sensitive was read. */
    ACCESS,
}

/**
 * Who did what to what. [details] holds ids and settings, never personal data:
 * entries are immutable, so nothing in them can be erased later.
 */
data class AuditRecord(
    val tenantId: TenantId,
    val actor: Actor,
    val action: String,
    val targetType: String,
    val targetId: String,
    val details: Map<String, String> = emptyMap(),
    val category: AuditCategory = AuditCategory.CHANGE,
)

/** An encoded [AuditRecord], ready for the service's outbox. */
class AuditMessage(
    val id: UUID,
    val tenantId: TenantId,
    val stream: String,
    val key: String,
    val type: String,
    val payload: ByteArray,
)

/**
 * Records in the transaction of the change: [publish] appends to the
 * service's outbox, so an entry exists exactly when its change was committed.
 */
class AuditTrail(
    private val time: TimeSource,
    private val publish: (AuditMessage) -> Unit,
) {
    private val ids = UuidV7(time)
    private val schema: Schema =
        checkNotNull(AuditTrail::class.java.getResource(SCHEMA)).openStream().use(Schema.Parser()::parse)
    private val encoder = BinaryMessageEncoder<GenericRecord>(GenericData.get(), schema)

    fun record(entry: AuditRecord) {
        val (actorType, actorId) =
            when (val actor = entry.actor) {
                is Actor.User -> "USER" to actor.id.toString()
                is Actor.Operator -> "OPERATOR" to actor.id.toString()
                is Actor.Service -> "SERVICE" to actor.name.value
                is Actor.Key -> "SERVICE" to "key ${actor.id}"
                Actor.System -> "SYSTEM" to "system"
            }
        val payload =
            GenericRecordBuilder(schema)
                .set("category", symbol("category", entry.category.name))
                .set("actorType", symbol("actorType", actorType))
                .set("actorId", actorId)
                .set("action", entry.action)
                .set("targetType", entry.targetType)
                .set("targetId", entry.targetId)
                .set("details", entry.details)
                .set("occurredAt", time.now().toEpochMilli())
                .build()
        val bytes = encoder.encode(payload).let { buffer -> ByteArray(buffer.remaining()).also(buffer::get) }
        publish(AuditMessage(ids.next(), entry.tenantId, STREAM, entry.targetId, TYPE, bytes))
    }

    private fun symbol(
        field: String,
        name: String,
    ) = GenericData.EnumSymbol(schema.getField(field).schema(), name)

    companion object {
        /** The outbox stream; its topic is `vivara.$STREAM`. */
        const val STREAM = "audit.entry.v1"
        const val TYPE = "AuditRecorded"
        private const val SCHEMA = "/platform-audit/audit-recorded/v1/1.avsc"
    }
}
