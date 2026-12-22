package io.github.adrianrevilla009.vivara.tenant.adapters.inbound

import io.github.adrianrevilla009.vivara.platform.errors.PlatformErrors
import io.github.adrianrevilla009.vivara.platform.errors.PlatformException
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.messaging.AvroEventCodec
import io.github.adrianrevilla009.vivara.platform.messaging.MalformedEventException
import io.github.adrianrevilla009.vivara.tenant.application.ActiveTenant
import io.kotest.assertions.throwables.shouldThrow
import io.mockk.confirmVerified
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.apache.avro.generic.GenericRecordBuilder
import org.apache.kafka.clients.consumer.ConsumerRecord
import org.junit.jupiter.api.Test
import org.springframework.dao.DataAccessResourceFailureException
import java.util.UUID

class TokenClaimsListenerTest {
    private val active = mockk<ActiveTenant>(relaxUnitFun = true)
    private val listener = TokenClaimsListener(active)
    private val tenant = TenantId.new()
    private val ana = ActorId.new()

    private fun event(
        type: String,
        payload: ByteArray = "unread".toByteArray(),
    ) = ConsumerRecord<String, ByteArray?>("topic", 0, 0, "key", payload).apply {
        mapOf("id" to UUID.randomUUID(), "tenant_id" to tenant, "type" to type)
            .forEach { (name, value) -> headers().add(name, "$value".toByteArray()) }
    }

    private fun membershipChanged(person: String): ConsumerRecord<String, ByteArray?> {
        val codec = AvroEventCodec.load("events/membership-changed/v1")
        val fields = mapOf("memberId" to "m", "personId" to person, "change" to "REMOVED", "role" to "COACH")
        val payload = GenericRecordBuilder(codec.schema).set("occurredAt", 1L)
        fields.forEach { (name, value) -> payload.set(name, value) }
        return event("MembershipChanged", codec.encode(payload.build()))
    }

    @Test
    fun `a changed membership refreshes the person, a changed status the tenant, the rest nobody`() {
        listener.on(membershipChanged("$ana"))
        listener.on(event("TenantStatusChanged"))
        listener.on(event("TenantCreated"))

        verify(exactly = 1) {
            active.refresh(ana, tenant)
            active.leave(tenant)
        }
        confirmVerified(active)
    }

    @Test
    fun `while Keycloak is down the event waits, a broken one does not`() {
        every { active.refresh(any(), any()) } throws PlatformException(PlatformErrors.UNAVAILABLE, "down")

        shouldThrow<DataAccessResourceFailureException> { listener.on(membershipChanged("$ana")) }
        shouldThrow<MalformedEventException> { listener.on(membershipChanged("nobody")) }
    }

    @Test
    fun `other problems stay what they are`() {
        every { active.leave(any()) } throws PlatformException(PlatformErrors.NOT_FOUND, "gone")

        shouldThrow<PlatformException> { listener.on(event("TenantStatusChanged")) }
    }
}
