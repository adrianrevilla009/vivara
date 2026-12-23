package io.github.adrianrevilla009.vivara.booking.adapters.inbound

import io.github.adrianrevilla009.vivara.booking.application.BookClasses
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.messaging.AvroEventCodec
import io.github.adrianrevilla009.vivara.platform.messaging.MalformedEventException
import io.github.adrianrevilla009.vivara.platform.messaging.toEnvelope
import org.apache.kafka.clients.consumer.ConsumerRecord
import org.springframework.kafka.annotation.KafkaListener
import org.springframework.stereotype.Component
import java.time.Instant

/** Follows who comes and goes. Only the newest event about a person counts, so repeats do no harm and need no inbox. */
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
        val person =
            runCatching { ActorId.parse(event["personId"].toString()) }
                .getOrElse { throw MalformedEventException("The event names no person", it) }
        val at = Instant.ofEpochMilli(event["occurredAt"] as Long)
        book.follow(envelope.tenantId, person, here = event["change"].toString() != "REMOVED", at)
    }

    companion object {
        const val TOPIC = "vivara.tenant.membership.v1"
    }
}
