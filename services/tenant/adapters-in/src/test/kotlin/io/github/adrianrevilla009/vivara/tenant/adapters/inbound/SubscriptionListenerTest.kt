package io.github.adrianrevilla009.vivara.tenant.adapters.inbound

import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.messaging.AvroEventCodec
import io.github.adrianrevilla009.vivara.platform.messaging.MalformedEventException
import io.github.adrianrevilla009.vivara.tenant.application.FollowBilling
import io.github.adrianrevilla009.vivara.tenant.domain.Plan
import io.kotest.assertions.throwables.shouldThrow
import io.mockk.confirmVerified
import io.mockk.mockk
import io.mockk.verify
import org.apache.avro.generic.GenericRecordBuilder
import org.apache.kafka.clients.consumer.ConsumerRecord
import org.junit.jupiter.api.Test
import java.time.Instant
import java.util.UUID

class SubscriptionListenerTest {
    private val follow = mockk<FollowBilling>(relaxed = true)
    private val listener = SubscriptionListener(follow)
    private val tenant = TenantId.new()

    private fun changed(
        plan: String,
        type: String = "SubscriptionChanged",
    ): ConsumerRecord<String, ByteArray?> {
        val codec = AvroEventCodec.load("events/subscription-changed/v1")
        val event =
            GenericRecordBuilder(codec.schema)
                .set("plan", plan)
                .set("occurredAt", 1L)
                .build()
        return ConsumerRecord<String, ByteArray?>("topic", 0, 0, "$tenant", codec.encode(event)).apply {
            mapOf("id" to UUID.randomUUID(), "tenant_id" to tenant, "type" to type)
                .forEach { (name, value) -> headers().add(name, "$value".toByteArray()) }
        }
    }

    @Test
    fun `a paid plan is given to the tenant, an unknown one to nobody`() {
        listener.on(changed("GROWTH", type = "SomethingElse"))
        shouldThrow<MalformedEventException> { listener.on(changed("GOLD")) }
        confirmVerified(follow)
        listener.on(changed("GROWTH"))
        verify(exactly = 1) { follow.planPaid(tenant, Plan.GROWTH, Instant.ofEpochMilli(1)) }
    }
}
