package io.github.adrianrevilla009.vivara.tenant.adapters.inbound

import io.github.adrianrevilla009.vivara.platform.messaging.AvroEventCodec
import io.github.adrianrevilla009.vivara.platform.messaging.MalformedEventException
import io.github.adrianrevilla009.vivara.platform.messaging.toEnvelope
import io.github.adrianrevilla009.vivara.tenant.application.FollowBilling
import io.github.adrianrevilla009.vivara.tenant.domain.Plan
import org.apache.kafka.clients.consumer.ConsumerRecord
import org.springframework.kafka.annotation.KafkaListener
import org.springframework.stereotype.Component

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
        val name = codec.decode(envelope.payload).get("plan").toString()
        val plan =
            Plan.entries.find { it.name == name } ?: throw MalformedEventException("The event names an unknown plan")
        follow.planPaid(envelope.tenantId, plan)
    }

    companion object {
        const val TOPIC = "vivara.billing.subscription.v1"
    }
}
