package io.github.adrianrevilla009.vivara.videosessions.adapters.inbound

import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.messaging.AvroEventCodec
import io.github.adrianrevilla009.vivara.platform.messaging.EventEnvelope
import io.github.adrianrevilla009.vivara.platform.messaging.MalformedEventException
import io.github.adrianrevilla009.vivara.platform.messaging.toEnvelope
import io.github.adrianrevilla009.vivara.videosessions.application.BookAppointments
import io.github.adrianrevilla009.vivara.videosessions.application.KeepNotes
import org.apache.avro.generic.GenericRecord
import org.apache.kafka.clients.consumer.ConsumerRecord
import org.springframework.kafka.annotation.KafkaListener
import org.springframework.stereotype.Component
import java.time.Instant

/** Follows what people agree to. The newest answer counts, whatever the order of the events. */
@Component
class ConsentListener(
    private val keep: KeepNotes,
) {
    private val answers =
        mapOf(
            "ConsentGranted" to AvroEventCodec.load("events/consent-granted/v1"),
            "ConsentWithdrawn" to AvroEventCodec.load("events/consent-withdrawn/v1"),
        )

    @KafkaListener(topics = [TOPIC], groupId = "video-sessions-consents")
    fun on(record: ConsumerRecord<String, ByteArray?>) {
        val envelope = record.toEnvelope()
        // Registrations, and types that do not exist yet, are none of our business.
        answers[envelope.type]?.let { follow(envelope, it.decode(envelope.payload)) }
    }

    private fun follow(
        envelope: EventEnvelope,
        event: GenericRecord,
    ) {
        if (envelope.tenantId != TenantId.PLATFORM) throw MalformedEventException("People belong to the platform")
        if (event["purpose"].toString() == "HEALTH_DATA") {
            val version = (event["version"] as Int).takeIf { envelope.type == "ConsentGranted" }
            keep.consent(event.person(), version, event.at())
        }
    }

    companion object {
        const val TOPIC = "vivara.identity.user.v1"
    }
}

/** Follows who comes, goes and changes their role. Only the newest event about a person counts. */
@Component
class MembershipListener(
    private val book: BookAppointments,
) {
    private val codec = AvroEventCodec.load("events/membership-changed/v1")

    @KafkaListener(topics = [TOPIC], groupId = "video-sessions-members")
    fun on(record: ConsumerRecord<String, ByteArray?>) {
        val envelope = record.toEnvelope()
        if (envelope.type != "MembershipChanged") return
        val event = codec.decode(envelope.payload)
        book.follow(
            envelope.tenantId,
            event.person(),
            here = event["change"].toString() != "REMOVED",
            offering = event["role"].toString() in PROFESSIONALS,
            event.at(),
        )
    }

    companion object {
        const val TOPIC = "vivara.tenant.membership.v1"

        /** The roles to which the tenant service gives `appointments:manage`. */
        val PROFESSIONALS = setOf("ADMIN", "COACH", "NUTRITIONIST")
    }
}

private fun GenericRecord.at(): Instant = Instant.ofEpochMilli(get("occurredAt") as Long)

private fun GenericRecord.person() =
    try {
        ActorId.parse(get("personId").toString())
    } catch (failure: IllegalArgumentException) {
        throw MalformedEventException("The event names no person", failure)
    }
