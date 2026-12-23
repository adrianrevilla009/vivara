package io.github.adrianrevilla009.vivara.photoanalysis.adapters.inbound

import io.github.adrianrevilla009.vivara.photoanalysis.application.FollowOthers
import io.github.adrianrevilla009.vivara.photoanalysis.domain.Plan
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

/** Follows what people agree to. The newest answer counts, whatever the order of the events. */
@Component
class ConsentListener(
    private val follow: FollowOthers,
) {
    private val answers =
        mapOf(
            "ConsentGranted" to AvroEventCodec.load("events/consent-granted/v1"),
            "ConsentWithdrawn" to AvroEventCodec.load("events/consent-withdrawn/v1"),
        )

    @KafkaListener(topics = [TOPIC], groupId = "photo-analysis-consents")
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
            follow.consent(personOf(event), version, event.at())
        }
    }

    private fun personOf(event: GenericRecord) =
        try {
            ActorId.parse(event["personId"].toString())
        } catch (failure: IllegalArgumentException) {
            throw MalformedEventException("The event names no person", failure)
        }

    companion object {
        const val TOPIC = "vivara.identity.user.v1"
    }
}

/** Follows what tenants pay, which says how much they can ask. */
@Component
class PlanListener(
    private val follow: FollowOthers,
) {
    private val codec = AvroEventCodec.load("events/entitlements-changed/v1")

    @KafkaListener(topics = [TOPIC], groupId = "photo-analysis-plans")
    fun on(record: ConsumerRecord<String, ByteArray?>) {
        val envelope = record.toEnvelope()
        if (envelope.type != "EntitlementsChanged") return
        val event = codec.decode(envelope.payload)
        val name = event["plan"].toString()
        val plan = Plan.entries.find { it.name == name } ?: throw MalformedEventException("The event names no plan")
        follow.plan(envelope.tenantId, plan, event.at())
    }

    companion object {
        const val TOPIC = "vivara.tenant.tenant.v1"
    }
}

private fun GenericRecord.at(): Instant = Instant.ofEpochMilli(get("occurredAt") as Long)
