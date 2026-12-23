package io.github.adrianrevilla009.vivara.billing.adapters.outbound

import io.github.adrianrevilla009.vivara.billing.application.BillingEvents
import io.github.adrianrevilla009.vivara.billing.domain.BookingPayment
import io.github.adrianrevilla009.vivara.billing.domain.BookingPaymentState
import io.github.adrianrevilla009.vivara.billing.domain.TenantPlan
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.kernel.id.UuidV7
import io.github.adrianrevilla009.vivara.platform.messaging.AvroEventCodec
import io.github.adrianrevilla009.vivara.platform.outbox.Outbox
import io.github.adrianrevilla009.vivara.platform.outbox.OutboxEvent
import org.apache.avro.generic.GenericRecordBuilder
import org.springframework.stereotype.Component
import java.time.Instant

/** Topics: `vivara.billing.credit-answer.v1`, keyed by booking, and `vivara.billing.subscription.v1`, by tenant. */
@Component
class OutboxBillingEvents(
    private val outbox: Outbox,
) : BillingEvents {
    private val answered = AvroEventCodec.load("events/credits-answered/v1")
    private val subscription = AvroEventCodec.load("events/subscription-changed/v1")

    override fun answered(
        tenant: TenantId,
        payment: BookingPayment,
        at: Instant,
    ) {
        val event =
            GenericRecordBuilder(answered.schema)
                .set("bookingId", "${payment.booking}")
                .set("paid", payment.state == BookingPaymentState.PAID)
                .set("occurredAt", at.toEpochMilli())
                .build()
        val key = "${payment.booking}"
        append(tenant, "billing.credit-answer.v1", key, "CreditsAnswered", answered.encode(event))
    }

    override fun planChanged(
        tenant: TenantId,
        plan: TenantPlan,
        at: Instant,
    ) {
        val event =
            GenericRecordBuilder(subscription.schema)
                .set("plan", plan.inForce.name)
                .set("occurredAt", at.toEpochMilli())
                .build()
        append(tenant, "billing.subscription.v1", "$tenant", "SubscriptionChanged", subscription.encode(event))
    }

    private fun append(
        tenant: TenantId,
        stream: String,
        key: String,
        type: String,
        payload: ByteArray,
    ) {
        outbox.append(OutboxEvent(UuidV7.generate(), tenant, stream, key, type, payload))
    }
}
