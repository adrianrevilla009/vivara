package io.github.adrianrevilla009.vivara.billing.adapters.inbound

import io.github.adrianrevilla009.vivara.billing.application.KeepCredits
import io.github.adrianrevilla009.vivara.billing.application.ProviderFailure
import io.github.adrianrevilla009.vivara.billing.application.SettleBookings
import io.github.adrianrevilla009.vivara.billing.domain.BookingId
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.messaging.AvroEventCodec
import io.github.adrianrevilla009.vivara.platform.messaging.MalformedEventException
import io.github.adrianrevilla009.vivara.platform.messaging.toEnvelope
import org.apache.avro.generic.GenericRecord
import org.apache.kafka.clients.consumer.ConsumerRecord
import org.springframework.dao.DataAccessResourceFailureException
import org.springframework.kafka.annotation.KafkaListener
import org.springframework.stereotype.Component
import java.time.Instant
import java.util.UUID

/** Bookings that need credits, or need them no more. The state of each booking tells repeats apart. */
@Component
class CreditRequestListener(
    private val settle: SettleBookings,
) {
    private val codec = AvroEventCodec.load("events/credits-requested/v1")

    @KafkaListener(topics = [TOPIC], groupId = "billing-bookings")
    fun on(record: ConsumerRecord<String, ByteArray?>) {
        val envelope = record.toEnvelope()
        if (envelope.type != "CreditsRequested") return
        val event = codec.decode(envelope.payload)
        val booking = read { BookingId(UUID.fromString(event.text("bookingId"))) }
        val person = read { ActorId.parse(event.text("personId")) }
        when (val action = event.text("action")) {
            "PAY" -> {
                val credits = read { (event["credits"] as Int).also { require(it > 0) } }
                settle.pay(envelope.tenantId, booking, person, credits)
            }

            "RELEASE" -> {
                settle.release(envelope.tenantId, booking, person)
            }

            else -> {
                throw MalformedEventException("Unknown action: $action")
            }
        }
    }

    companion object {
        const val TOPIC = "vivara.booking.credit-request.v1"
    }
}

/** Who leaves a tenant stops paying it. Repeats find nothing left to end. */
@Component
class MembershipListener(
    private val keep: KeepCredits,
) {
    private val codec = AvroEventCodec.load("events/membership-changed/v1")

    @KafkaListener(topics = [TOPIC], groupId = "billing-members")
    fun on(record: ConsumerRecord<String, ByteArray?>) {
        val envelope = record.toEnvelope()
        if (envelope.type != "MembershipChanged") return
        val event = codec.decode(envelope.payload)
        if (event.text("change") == "REMOVED") {
            val person = read { ActorId.parse(event.text("personId")) }
            try {
                keep.left(envelope.tenantId, person, Instant.ofEpochMilli(event["occurredAt"] as Long))
            } catch (failure: ProviderFailure) {
                if (!failure.isTemporary) throw failure
                // The error handler waits for as long as a store is down; for this event Stripe is one.
                throw DataAccessResourceFailureException("Memberships cannot be ended now", failure)
            }
        }
    }

    companion object {
        const val TOPIC = "vivara.tenant.membership.v1"
    }
}

private fun GenericRecord.text(field: String) = get(field).toString()

private fun <T> read(fields: () -> T): T =
    runCatching(fields).getOrElse { throw MalformedEventException("The event has a field that cannot be read", it) }
