package io.github.adrianrevilla009.vivara.audit.adapters.inbound

import io.github.adrianrevilla009.vivara.audit.application.AuditLog
import io.github.adrianrevilla009.vivara.audit.domain.ActorType
import io.github.adrianrevilla009.vivara.audit.domain.AuditEntry
import io.github.adrianrevilla009.vivara.audit.domain.Category
import io.github.adrianrevilla009.vivara.audit.domain.EntryId
import io.github.adrianrevilla009.vivara.audit.domain.RecordedActor
import io.github.adrianrevilla009.vivara.audit.domain.Target
import io.github.adrianrevilla009.vivara.platform.messaging.AvroEventCodec
import io.github.adrianrevilla009.vivara.platform.messaging.EventEnvelope
import io.github.adrianrevilla009.vivara.platform.messaging.MalformedEventException
import io.github.adrianrevilla009.vivara.platform.messaging.toEnvelope
import org.apache.avro.generic.GenericRecord
import org.apache.kafka.clients.consumer.ConsumerRecord
import org.springframework.kafka.annotation.KafkaListener
import org.springframework.stereotype.Component
import java.time.Instant

/** Stores what the services report; the event id makes a redelivery harmless. */
@Component
class AuditRecordedListener(
    private val log: AuditLog,
) {
    private val codec = AvroEventCodec.load("events/audit-recorded/v1")

    @KafkaListener(topics = [TOPIC], groupId = "audit-entries")
    fun on(record: ConsumerRecord<String, ByteArray?>) {
        val envelope = record.toEnvelope()
        if (envelope.type != "AuditRecorded") return // a newer producer may add event types to the stream
        log.append(codec.decode(envelope.payload).toEntry(envelope))
    }

    private fun GenericRecord.toEntry(envelope: EventEnvelope): AuditEntry =
        try {
            AuditEntry(
                id = EntryId(envelope.id),
                tenantId = envelope.tenantId,
                category = Category.valueOf(text("category")),
                actor = RecordedActor(ActorType.valueOf(text("actorType")), text("actorId")),
                action = text("action"),
                target = Target(text("targetType"), text("targetId")),
                details = (get("details") as Map<*, *>).entries.associate { (key, value) -> "$key" to "$value" },
                occurredAt = Instant.ofEpochMilli(get("occurredAt") as Long),
            )
        } catch (failure: IllegalArgumentException) {
            throw MalformedEventException("The audit entry is not complete", failure)
        }

    private fun GenericRecord.text(field: String) = get(field).toString()

    companion object {
        const val TOPIC = "vivara.audit.entry.v1"
    }
}
