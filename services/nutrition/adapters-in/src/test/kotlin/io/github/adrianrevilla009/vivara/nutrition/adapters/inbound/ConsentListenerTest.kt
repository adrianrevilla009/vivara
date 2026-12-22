package io.github.adrianrevilla009.vivara.nutrition.adapters.inbound

import io.github.adrianrevilla009.vivara.nutrition.application.FollowConsents
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.messaging.AvroEventCodec
import io.github.adrianrevilla009.vivara.platform.messaging.MalformedEventException
import io.kotest.assertions.throwables.shouldThrow
import io.mockk.confirmVerified
import io.mockk.mockk
import io.mockk.verify
import org.apache.avro.generic.GenericRecordBuilder
import org.apache.kafka.clients.consumer.ConsumerRecord
import org.junit.jupiter.api.Test
import java.time.Instant
import java.util.UUID

class ConsentListenerTest {
    private val consents = mockk<FollowConsents>(relaxed = true)
    private val listener = ConsentListener(consents)
    private val person = ActorId.new()

    private fun send(
        type: String,
        purpose: String = "HEALTH_DATA",
        personId: String = "$person",
        tenant: TenantId = TenantId.PLATFORM,
    ) {
        val schema = if (type == "ConsentWithdrawn") "consent-withdrawn" else "consent-granted"
        val codec = AvroEventCodec.load("events/$schema/v1")
        val event =
            GenericRecordBuilder(codec.schema)
                .set("personId", personId)
                .set("purpose", purpose)
                .set("version", 3)
                .set("occurredAt", 1_000L)
                .build()
        val record = ConsumerRecord<String, ByteArray?>(ConsentListener.TOPIC, 0, 0, "1", codec.encode(event))
        mapOf("id" to "${UUID.randomUUID()}", "tenant_id" to "$tenant", "type" to type)
            .forEach { (name, value) -> record.headers().add(name, value.toByteArray()) }
        listener.on(record)
    }

    @Test
    fun `the answer about health data is remembered with its time`() {
        send("ConsentGranted")
        send("ConsentWithdrawn")

        verify { consents.record(person, 3, Instant.ofEpochMilli(1_000)) }
        verify { consents.record(person, null, Instant.ofEpochMilli(1_000)) }
    }

    @Test
    fun `other purposes and other events are none of our business`() {
        send("ConsentGranted", purpose = "MARKETING")
        send("UserRegistered")

        confirmVerified(consents)
    }

    @Test
    fun `an event nobody can use goes aside`() {
        shouldThrow<MalformedEventException> { send("ConsentGranted", personId = "somebody") }
        shouldThrow<MalformedEventException> { send("ConsentGranted", tenant = TenantId.new()) }

        confirmVerified(consents)
    }
}
