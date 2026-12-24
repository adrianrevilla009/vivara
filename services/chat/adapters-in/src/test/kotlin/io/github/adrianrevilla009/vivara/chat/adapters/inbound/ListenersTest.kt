package io.github.adrianrevilla009.vivara.chat.adapters.inbound

import io.github.adrianrevilla009.vivara.chat.application.KnowPeople
import io.github.adrianrevilla009.vivara.chat.application.Standing
import io.github.adrianrevilla009.vivara.chat.application.TellWhoWaits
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
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import java.time.Instant
import java.util.UUID

class ListenersTest {
    private val know = mockk<KnowPeople>(relaxed = true)
    private val person = ActorId.new()
    private val gym = TenantId.new()

    private fun hear(
        role: String = "COACH",
        change: String = "JOINED",
        type: String = "MembershipChanged",
        personId: String = "$person",
    ) {
        val codec = AvroEventCodec.load("events/membership-changed/v1")
        val event =
            GenericRecordBuilder(codec.schema)
                .set("memberId", "${UUID.randomUUID()}")
                .set("personId", personId)
                .set("role", role)
                .set("change", change)
                .set("occurredAt", 1_000L)
                .build()
        val record = ConsumerRecord<String, ByteArray?>("topic", 0, 0, "1", codec.encode(event))
        mapOf("id" to "${UUID.randomUUID()}", "tenant_id" to "$gym", "type" to type)
            .forEach { (name, value) -> record.headers().add(name, value.toByteArray()) }
        MembershipListener(know).on(record)
    }

    @ParameterizedTest
    @CsvSource("COACH, JOINED, true, TEAM", "CLIENT, ROLE_CHANGED, true, CLIENT", "ADMIN, REMOVED, false, MODERATOR")
    fun `who comes, goes and what they are is followed`(
        role: String,
        change: String,
        here: Boolean,
        standing: Standing,
    ) {
        hear(role, change)

        verify { know.follow(gym, person, here, standing, Instant.ofEpochMilli(1_000)) }
    }

    @Test
    fun `other events are none of our business`() {
        hear(type = "TenantCreated")

        confirmVerified(know)
    }

    @Test
    fun `an event nobody can use goes aside`() {
        shouldThrow<MalformedEventException> { hear(personId = "somebody") }
    }

    @Test
    fun `the schedule tells who waits`() {
        val tell = mockk<TellWhoWaits>(relaxed = true)
        TellSchedule(tell).tell()

        verify { tell.tell() }
    }
}
