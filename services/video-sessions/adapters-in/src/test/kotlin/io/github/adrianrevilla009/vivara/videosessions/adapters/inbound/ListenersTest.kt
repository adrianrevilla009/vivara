package io.github.adrianrevilla009.vivara.videosessions.adapters.inbound

import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.messaging.AvroEventCodec
import io.github.adrianrevilla009.vivara.platform.messaging.MalformedEventException
import io.github.adrianrevilla009.vivara.videosessions.application.BookAppointments
import io.github.adrianrevilla009.vivara.videosessions.application.HoldSessions
import io.github.adrianrevilla009.vivara.videosessions.application.KeepNotes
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
    private val keep = mockk<KeepNotes>(relaxed = true)
    private val book = mockk<BookAppointments>(relaxed = true)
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
        ConsentListener(keep).on(record(type, schema, tenant, fields))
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
        MembershipListener(book).on(record(type, "membership-changed", gym, fields))
    }

    @Test
    fun `the answer about health data is remembered with its time`() {
        answer("ConsentGranted")
        answer("ConsentWithdrawn")

        verify { keep.consent(person, 3, at) }
        verify { keep.consent(person, null, at) }
    }

    @Test
    fun `other purposes and other events are none of our business`() {
        answer("ConsentGranted", purpose = "MARKETING")
        answer("UserRegistered")
        membership("COACH", "JOINED", type = "TenantCreated")

        confirmVerified(keep, book)
    }

    @Test
    fun `an event nobody can use goes aside`() {
        shouldThrow<MalformedEventException> { answer("ConsentGranted", personId = "somebody") }
        shouldThrow<MalformedEventException> { answer("ConsentGranted", tenant = TenantId.new()) }

        confirmVerified(keep)
    }

    @ParameterizedTest
    @CsvSource(
        "COACH, JOINED, true, true",
        "NUTRITIONIST, ROLE_CHANGED, true, true",
        "ADMIN, JOINED, true, true",
        "CLIENT, ROLE_CHANGED, true, false",
        "COACH, REMOVED, false, true",
    )
    fun `who is here and who may hold appointments is followed`(
        role: String,
        change: String,
        here: Boolean,
        offering: Boolean,
    ) {
        membership(role, change)

        verify { book.follow(gym, person, here, offering, at) }
    }

    @Test
    fun `the schedule closes what nobody closed`() {
        val hold = mockk<HoldSessions>(relaxed = true)

        TidySchedule(hold).tidy()

        verify { hold.tidy() }
    }
}
