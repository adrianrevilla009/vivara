package io.github.adrianrevilla009.vivara.billing.adapters.outbound

import io.github.adrianrevilla009.vivara.billing.domain.BookingId
import io.github.adrianrevilla009.vivara.billing.domain.BookingPayment
import io.github.adrianrevilla009.vivara.billing.domain.BookingPaymentState
import io.github.adrianrevilla009.vivara.billing.domain.Plan
import io.github.adrianrevilla009.vivara.billing.domain.Subscription
import io.github.adrianrevilla009.vivara.billing.domain.SubscriptionRef
import io.github.adrianrevilla009.vivara.billing.domain.SubscriptionStatus
import io.github.adrianrevilla009.vivara.billing.domain.TenantPlan
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.kernel.id.UuidV7
import io.github.adrianrevilla009.vivara.platform.messaging.AvroEventCodec
import io.github.adrianrevilla009.vivara.platform.outbox.Outbox
import io.github.adrianrevilla009.vivara.platform.outbox.OutboxEvent
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import org.junit.jupiter.api.Test
import java.time.Instant

class OutboxBillingEventsTest {
    private val sent = mutableListOf<OutboxEvent>()
    private val outbox = mockk<Outbox> { every { append(capture(sent)) } returns Unit }
    private val events = OutboxBillingEvents(outbox)
    private val tenant = TenantId.new()
    private val now = Instant.parse("2026-06-01T10:00:00Z")

    @Test
    fun `only a paid booking is answered with yes`() {
        val payment = BookingPayment(BookingId(UuidV7.generate()), ActorId.new(), BookingPaymentState.PAID)
        BookingPaymentState.entries.forEach { events.answered(tenant, payment.copy(state = it), now) }
        val codec = AvroEventCodec.load("events/credits-answered/v1")
        sent.map { codec.decode(it.payload)["paid"] } shouldContainExactly listOf(true, false, false)
        sent.first().run { listOf(stream, key, type) } shouldContainExactly
            listOf("billing.credit-answer.v1", "${payment.booking}", "CreditsAnswered")
    }

    @Test
    fun `others hear of the plan in force`() {
        val over = Subscription(SubscriptionRef("sub_1"), SubscriptionStatus.ENDED, false, null)
        events.planChanged(tenant, TenantPlan(Plan.GROWTH, over), now)
        val event = sent.single()
        event.run { listOf(stream, key, type) } shouldContainExactly
            listOf("billing.subscription.v1", "$tenant", "SubscriptionChanged")
        AvroEventCodec.load("events/subscription-changed/v1").decode(event.payload)["plan"].toString() shouldBe
            "STARTER"
    }
}
