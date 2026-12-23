package io.github.adrianrevilla009.vivara.booking.adapters.inbound

import io.github.adrianrevilla009.vivara.booking.application.BookClasses
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.messaging.AvroEventCodec
import io.github.adrianrevilla009.vivara.platform.messaging.MalformedEventException
import io.github.adrianrevilla009.vivara.platform.messaging.toEnvelope
import org.apache.kafka.clients.consumer.ConsumerRecord
import org.springframework.kafka.annotation.KafkaListener
import org.springframework.stereotype.Component

/** Gives back the seats of people who leave a tenant. Doing it twice changes nothing, so events are not counted. */
@Component
class MembershipListener(
    private val book: BookClasses,
) {
    private val codec = AvroEventCodec.load("events/membership-changed/v1")

    @KafkaListener(topics = [TOPIC], groupId = "booking-members")
    fun on(record: ConsumerRecord<String, ByteArray?>) {
        val envelope = record.toEnvelope()
        if (envelope.type != "MembershipChanged") return
        val event = codec.decode(envelope.payload)
        if (event["change"].toString() == "REMOVED") {
            val person =
                runCatching { ActorId.parse(event["personId"].toString()) }
                    .getOrElse { throw MalformedEventException("The event names no person", it) }
            book.leave(envelope.tenantId, person)
        }
    }

    companion object {
        const val TOPIC = "vivara.tenant.membership.v1"
    }
}
