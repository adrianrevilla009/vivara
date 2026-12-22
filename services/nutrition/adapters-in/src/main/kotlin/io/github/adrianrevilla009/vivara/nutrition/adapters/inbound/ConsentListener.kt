package io.github.adrianrevilla009.vivara.nutrition.adapters.inbound

import io.github.adrianrevilla009.vivara.nutrition.application.FollowConsents
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.messaging.AvroEventCodec
import io.github.adrianrevilla009.vivara.platform.messaging.EventEnvelope
import io.github.adrianrevilla009.vivara.platform.messaging.MalformedEventException
import io.github.adrianrevilla009.vivara.platform.messaging.toEnvelope
import org.apache.avro.generic.GenericRecord
import org.apache.kafka.clients.consumer.ConsumerRecord
import org.springframework.kafka.annotation.KafkaListener
import org.springframework.stereotype.Component
import java.time.Instant

/**
 * Follows what people agree to. The newest answer counts, whatever the order of
 * the events, so no list of handled events is needed.
 */
@Component
class ConsentListener(
    private val consents: FollowConsents,
) {
    private val answers =
        mapOf(
            "ConsentGranted" to AvroEventCodec.load("events/consent-granted/v1"),
            "ConsentWithdrawn" to AvroEventCodec.load("events/consent-withdrawn/v1"),
        )

    @KafkaListener(topics = [TOPIC], groupId = "nutrition-consents")
    fun on(record: ConsumerRecord<String, ByteArray?>) {
        val envelope = record.toEnvelope()
        // Registrations, and types that do not exist yet, are none of our business.
        answers[envelope.type]?.let { codec -> follow(envelope, codec.decode(envelope.payload)) }
    }

    private fun follow(
        envelope: EventEnvelope,
        event: GenericRecord,
    ) {
        if (envelope.tenantId != TenantId.PLATFORM) throw MalformedEventException("People belong to the platform")
        if (event["purpose"].toString() == "HEALTH_DATA") {
            val at = Instant.ofEpochMilli(event["occurredAt"] as Long)
            val version = (event["version"] as Int).takeIf { envelope.type == "ConsentGranted" }
            consents.record(personId(event["personId"].toString()), version, at)
        }
    }

    private fun personId(text: String) =
        try {
            ActorId.parse(text)
        } catch (failure: IllegalArgumentException) {
            throw MalformedEventException("The event names no person", failure)
        }

    companion object {
        const val TOPIC = "vivara.identity.user.v1"
    }
}
