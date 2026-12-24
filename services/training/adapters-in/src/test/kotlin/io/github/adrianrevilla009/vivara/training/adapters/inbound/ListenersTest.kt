package io.github.adrianrevilla009.vivara.training.adapters.inbound

import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.messaging.AvroEventCodec
import io.github.adrianrevilla009.vivara.platform.messaging.MalformedEventException
import io.github.adrianrevilla009.vivara.training.application.FollowPeople
import io.kotest.assertions.throwables.shouldThrow
import io.mockk.confirmVerified
import io.mockk.mockk
import io.mockk.verify
import org.apache.avro.generic.GenericRecordBuilder
import org.apache.kafka.clients.consumer.ConsumerRecord
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import java.time.Instant
import java.util.UUID

class ListenersTest {
    private val people = mockk<FollowPeople>(relaxed = true)
    private val person = ActorId.new()
    private val gym = TenantId.new()
    private val at = Instant.ofEpochMilli(1_000)

    private fun record(
        type: String,
        schema: String,
        tenant: TenantId,
        fields: Map<String, Any?>,
    ): ConsumerRecord<String, ByteArray?> {
        val codec = AvroEventCodec.load("events/$schema/v1")
        val event = GenericRecordBuilder(codec.schema).apply { fields.forEach { (name, value) -> set(name, value) } }
        return ConsumerRecord<String, ByteArray?>("topic", 0, 0, "1", codec.encode(event.build())).apply {
            mapOf("id" to "${UUID.randomUUID()}", "tenant_id" to "$tenant", "type" to type)
                .forEach { (name, value) -> headers().add(name, value.toByteArray()) }
        }
    }

    private fun answer(
        type: String,
        purpose: String = "HEALTH_DATA",
        personId: String = "$person",
        tenant: TenantId = TenantId.PLATFORM,
    ) {
        val schema = if (type == "ConsentWithdrawn") "consent-withdrawn" else "consent-granted"
        val fields = mapOf("personId" to personId, "purpose" to purpose, "version" to 3, "occurredAt" to 1_000L)
        ConsentListener(people).on(record(type, schema, tenant, fields))
    }

    private fun membership(
        role: String,
        change: String,
        type: String = "MembershipChanged",
    ) {
        val fields =
            mapOf(
                "memberId" to "${UUID.randomUUID()}",
                "personId" to "$person",
                "role" to role,
                "change" to change,
                "occurredAt" to 1_000L,
            )
        MembershipListener(people).on(record(type, "membership-changed", gym, fields))
    }

    @Test
    fun `the answer about health data is remembered with its time`() {
        answer("ConsentGranted")
        answer("ConsentWithdrawn")

        verify { people.consent(person, 3, at) }
        verify { people.consent(person, null, at) }
    }

    @Test
    fun `other purposes and other events are none of our business`() {
        answer("ConsentGranted", purpose = "MARKETING")
        answer("UserRegistered")
        membership("COACH", "JOINED", type = "TenantCreated")

        confirmVerified(people)
    }

    @Test
    fun `an event nobody can use goes aside`() {
        shouldThrow<MalformedEventException> { answer("ConsentGranted", personId = "somebody") }
        shouldThrow<MalformedEventException> { answer("ConsentGranted", tenant = TenantId.new()) }

        confirmVerified(people)
    }

    @ParameterizedTest
    @CsvSource("COACH, JOINED, true", "CLIENT, ROLE_CHANGED, true", "CLIENT, REMOVED, false")
    fun `who is here is followed`(
        role: String,
        change: String,
        here: Boolean,
    ) {
        membership(role, change)

        verify { people.member(gym, person, here, at) }
    }
}
