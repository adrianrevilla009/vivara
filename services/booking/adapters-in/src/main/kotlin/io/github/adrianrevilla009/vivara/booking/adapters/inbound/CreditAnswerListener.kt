package io.github.adrianrevilla009.vivara.booking.adapters.inbound

import io.github.adrianrevilla009.vivara.booking.application.SettlePayments
import io.github.adrianrevilla009.vivara.booking.domain.BookingId
import io.github.adrianrevilla009.vivara.booking.domain.PaymentAnswer
import io.github.adrianrevilla009.vivara.platform.messaging.AvroEventCodec
import io.github.adrianrevilla009.vivara.platform.messaging.MalformedEventException
import io.github.adrianrevilla009.vivara.platform.messaging.toEnvelope
import org.apache.kafka.clients.consumer.ConsumerRecord
import org.springframework.kafka.annotation.KafkaListener
import org.springframework.stereotype.Component

/** What billing says about a booking. Only one that waits for it listens, so repeats do no harm. */
@Component
class CreditAnswerListener(
    private val settle: SettlePayments,
) {
    private val codec = AvroEventCodec.load("events/credits-answered/v1")

    @KafkaListener(topics = [TOPIC], groupId = "booking-payments")
    fun on(record: ConsumerRecord<String, ByteArray?>) {
        val envelope = record.toEnvelope()
        if (envelope.type != "CreditsAnswered") return
        val event = codec.decode(envelope.payload)
        val booking =
            runCatching { BookingId.parse(event["bookingId"].toString()) }
                .getOrElse { throw MalformedEventException("The event names no booking", it) }
        val answer = if (event["paid"] as Boolean) PaymentAnswer.PAID else PaymentAnswer.NOT_ENOUGH
        settle.answer(envelope.tenantId, booking, answer)
    }

    companion object {
        const val TOPIC = "vivara.billing.credit-answer.v1"
    }
}
