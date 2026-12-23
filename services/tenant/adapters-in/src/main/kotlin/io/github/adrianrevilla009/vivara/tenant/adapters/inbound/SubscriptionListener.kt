package io.github.adrianrevilla009.vivara.tenant.adapters.inbound

import io.github.adrianrevilla009.vivara.platform.messaging.AvroEventCodec
import io.github.adrianrevilla009.vivara.platform.messaging.MalformedEventException
import io.github.adrianrevilla009.vivara.platform.messaging.toEnvelope
import io.github.adrianrevilla009.vivara.tenant.application.FollowBilling
import io.github.adrianrevilla009.vivara.tenant.domain.Plan
import org.apache.kafka.clients.consumer.ConsumerRecord
import org.springframework.kafka.annotation.KafkaListener
import org.springframework.stereotype.Component
import java.time.Instant

/** Gives a tenant the plan that billing says is in force. */
@Component
class SubscriptionListener(
    private val follow: FollowBilling,
) {
    private val codec = AvroEventCodec.load("events/subscription-changed/v1")

    @KafkaListener(topics = [TOPIC], groupId = "tenant-plans")
    fun on(record: ConsumerRecord<String, ByteArray?>) {
        val envelope = record.toEnvelope()
        if (envelope.type != "SubscriptionChanged") return
        val event = codec.decode(envelope.payload)
        val name = event["plan"].toString()
        val plan =
            Plan.entries.find { it.name == name } ?: throw MalformedEventException("The event names an unknown plan")
        follow.planPaid(envelope.tenantId, plan, Instant.ofEpochMilli(event["occurredAt"] as Long))
    }

    companion object {
        const val TOPIC = "vivara.billing.subscription.v1"
    }
}
