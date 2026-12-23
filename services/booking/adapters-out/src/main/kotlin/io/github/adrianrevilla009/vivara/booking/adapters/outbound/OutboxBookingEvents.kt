package io.github.adrianrevilla009.vivara.booking.adapters.outbound

import io.github.adrianrevilla009.vivara.booking.application.BookingEvents
import io.github.adrianrevilla009.vivara.booking.application.Till
import io.github.adrianrevilla009.vivara.booking.domain.Booking
import io.github.adrianrevilla009.vivara.booking.domain.Changed
import io.github.adrianrevilla009.vivara.booking.domain.ClassSession
import io.github.adrianrevilla009.vivara.booking.domain.CreditAction
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.kernel.id.UuidV7
import io.github.adrianrevilla009.vivara.platform.messaging.AvroEventCodec
import io.github.adrianrevilla009.vivara.platform.outbox.Outbox
import io.github.adrianrevilla009.vivara.platform.outbox.OutboxEvent
import org.apache.avro.generic.GenericRecordBuilder
import org.springframework.stereotype.Component
import java.time.Instant

/** Publishes to `vivara.booking.booking.v1`, keyed by booking. */
@Component
class OutboxBookingEvents(
    private val outbox: Outbox,
) : BookingEvents {
    private val codec = AvroEventCodec.load("events/booking-changed/v1")

    override fun changed(
        tenant: TenantId,
        session: ClassSession,
        changed: Changed,
        at: Instant,
    ) {
        val booking = changed.booking
        val payload =
            GenericRecordBuilder(codec.schema)
                .set("bookingId", "${booking.id}")
                .set("revision", booking.revision)
                .set("change", changed.change.name)
                .set("status", booking.status.name)
                .set("personId", "${booking.person}")
                .set("classId", "${session.id}")
                .set("className", session.name.value)
                .set("place", session.place.value)
                .set("timeZone", session.zone.id)
                .set("startsAt", session.startsAt.toEpochMilli())
                .set("endsAt", session.endsAt.toEpochMilli())
                .set("occurredAt", at.toEpochMilli())
                .build()
        outbox.append(
            OutboxEvent(
                id = UuidV7.generate(),
                tenantId = tenant,
                stream = "booking.booking.v1",
                key = "${booking.id}",
                type = "BookingChanged",
                payload = codec.encode(payload),
            ),
        )
    }
}

/** Publishes to `vivara.booking.credit-request.v1`, keyed by booking, so that its requests stay in order. */
@Component
class OutboxTill(
    private val outbox: Outbox,
) : Till {
    private val codec = AvroEventCodec.load("events/credits-requested/v1")

    override fun ask(
        tenant: TenantId,
        booking: Booking,
        action: CreditAction,
        credits: Int,
        at: Instant,
    ) {
        val payload =
            GenericRecordBuilder(codec.schema)
                .set("bookingId", "${booking.id}")
                .set("action", action.name)
                .set("personId", "${booking.person}")
                .set("credits", credits)
                .set("occurredAt", at.toEpochMilli())
                .build()
        outbox.append(
            OutboxEvent(
                id = UuidV7.generate(),
                tenantId = tenant,
                stream = "booking.credit-request.v1",
                key = "${booking.id}",
                type = "CreditsRequested",
                payload = codec.encode(payload),
            ),
        )
    }
}
