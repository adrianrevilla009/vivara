package io.github.adrianrevilla009.vivara.billing.adapters.inbound

import io.github.adrianrevilla009.vivara.billing.application.KeepCredits
import io.github.adrianrevilla009.vivara.billing.application.ProviderFailure
import io.github.adrianrevilla009.vivara.billing.application.SettleBookings
import io.github.adrianrevilla009.vivara.billing.domain.BookingId
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.kernel.id.UuidV7
import io.github.adrianrevilla009.vivara.platform.messaging.AvroEventCodec
import io.github.adrianrevilla009.vivara.platform.messaging.MalformedEventException
import io.kotest.assertions.throwables.shouldThrow
import io.mockk.confirmVerified
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.apache.avro.generic.GenericRecordBuilder
import org.apache.kafka.clients.consumer.ConsumerRecord
import org.junit.jupiter.api.Test
import org.springframework.dao.DataAccessResourceFailureException
import java.time.Instant

class ListenersTest {
    private val settle = mockk<SettleBookings>(relaxed = true)
    private val keep = mockk<KeepCredits>(relaxed = true)
    private val requests = CreditRequestListener(settle)
    private val members = MembershipListener(keep)
    private val tenant = TenantId.new()
    private val person = ActorId.new()
    private val booking = BookingId(UuidV7.generate())

    private fun record(
        type: String,
        payload: ByteArray,
    ) = ConsumerRecord<String, ByteArray?>("t", 0, 0, "k", payload).apply {
        mapOf("id" to "${UuidV7.generate()}", "tenant_id" to "$tenant", "type" to type)
            .forEach { (key, value) -> headers().add(key, value.toByteArray()) }
    }

    private fun request(
        action: String,
        credits: Int = 2,
        type: String = "CreditsRequested",
    ): ConsumerRecord<String, ByteArray?> {
        val codec = AvroEventCodec.load("events/credits-requested/v1")
        val event =
            GenericRecordBuilder(codec.schema)
                .set("bookingId", "$booking")
                .set("action", action)
                .set("personId", "$person")
                .set("credits", credits)
                .set("occurredAt", 1L)
                .build()
        return record(type, codec.encode(event))
    }

    private fun member(
        change: String,
        type: String = "MembershipChanged",
    ): ConsumerRecord<String, ByteArray?> {
        val codec = AvroEventCodec.load("events/membership-changed/v1")
        val event =
            GenericRecordBuilder(codec.schema)
                .set("memberId", "${UuidV7.generate()}")
                .set("personId", "$person")
                .set("change", change)
                .set("role", "CLIENT")
                .set("occurredAt", 1L)
                .build()
        return record(type, codec.encode(event))
    }

    @Test
    fun `bookings ask for credits and let them go`() {
        requests.on(request("PAY", type = "SomethingElse"))
        confirmVerified(settle)
        requests.on(request("PAY"))
        verify(exactly = 1) { settle.pay(tenant, booking, person, 2) }
        requests.on(request("RELEASE"))
        verify(exactly = 1) { settle.release(tenant, booking, person) }
    }

    @Test
    fun `a request nobody understands is set aside`() {
        shouldThrow<MalformedEventException> { requests.on(request("PAY", credits = 0)) }
        shouldThrow<MalformedEventException> { requests.on(request("STEAL")) }
        confirmVerified(settle)
    }

    @Test
    fun `only those who leave matter`() {
        members.on(member("JOINED"))
        members.on(member("REMOVED", type = "SomethingElse"))
        confirmVerified(keep)
        members.on(member("REMOVED"))
        verify(exactly = 1) { keep.left(tenant, person, Instant.ofEpochMilli(1)) }
    }

    @Test
    fun `while Stripe is away the event waits, a request it refuses does not`() {
        every { keep.left(any(), any(), any()) } throws ProviderFailure("Away")
        shouldThrow<DataAccessResourceFailureException> { members.on(member("REMOVED")) }
        every { keep.left(any(), any(), any()) } throws ProviderFailure("Refused", isTemporary = false)
        shouldThrow<ProviderFailure> { members.on(member("REMOVED")) }
    }
}
