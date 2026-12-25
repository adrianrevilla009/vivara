package io.github.adrianrevilla009.vivara.integration.adapters.inbound

import io.github.adrianrevilla009.vivara.integration.application.ManageKeys
import io.github.adrianrevilla009.vivara.integration.application.TellNews
import io.github.adrianrevilla009.vivara.integration.domain.News
import io.github.adrianrevilla009.vivara.integration.domain.Topic
import io.github.adrianrevilla009.vivara.platform.errors.PlatformErrors
import io.github.adrianrevilla009.vivara.platform.errors.PlatformException
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.messaging.AvroEventCodec
import io.github.adrianrevilla009.vivara.platform.messaging.MalformedEventException
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import io.mockk.confirmVerified
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import org.apache.avro.generic.GenericRecordBuilder
import org.apache.kafka.clients.consumer.ConsumerRecord
import org.junit.jupiter.api.Test
import org.springframework.dao.DataAccessResourceFailureException
import java.util.UUID

class ListenersTest {
    private val tell = mockk<TellNews>(relaxed = true)
    private val keys = mockk<ManageKeys>(relaxed = true)
    private val gym = TenantId.new()
    private val event = UUID.randomUUID()
    private val member = UUID.randomUUID()
    private val leo = ActorId.new()
    private val eva = ActorId.new()

    private fun record(
        type: String,
        schema: String,
        fields: Map<String, Any?>,
    ): ConsumerRecord<String, ByteArray?> {
        val codec = AvroEventCodec.load("events/$schema/v1")
        val builder = GenericRecordBuilder(codec.schema)
        fields.forEach { (name, value) -> builder.set(name, value) }
        return ConsumerRecord<String, ByteArray?>("topic", 0, 0, "1", codec.encode(builder.build())).apply {
            mapOf("id" to "$event", "tenant_id" to "$gym", "type" to type)
                .forEach { (name, value) -> headers().add(name, value.toByteArray()) }
        }
    }

    private fun told(send: NewsListener.() -> Unit): News {
        NewsListener(tell).send()
        val news = slot<News>()
        verify { tell.hear(gym, capture(news)) }
        return news.captured
    }

    private fun member(person: String) =
        mapOf(
            "memberId" to "$member",
            "personId" to person,
            "role" to "CLIENT",
            "change" to "JOINED",
            "occurredAt" to 1_000L,
        )

    @Test
    fun `a new member is told with the names that receivers know`() {
        told { onMember(record("MembershipChanged", "membership-changed", member("$leo"))) } shouldBe
            News(
                event,
                Topic.MEMBER,
                """{"id":"$event","type":"member.changed","timestamp":"1970-01-01T00:00:01Z","tenantId":"$gym",""" +
                    """"data":{"memberId":"$member","personId":"$leo","change":"JOINED","role":"CLIENT"}}""",
                setOf(leo),
            )
    }

    @Test
    fun `other events are not told, and one nobody can read goes aside`() {
        val listener = NewsListener(tell)
        listener.onMember(record("TenantCreated", "membership-changed", member("$leo")))
        shouldThrow<MalformedEventException> {
            listener.onMember(record("MembershipChanged", "membership-changed", member("somebody")))
        }
        shouldThrow<MalformedEventException> {
            listener.onBooking(record("BookingChanged", "membership-changed", member("$leo")))
        }
        confirmVerified(tell)
    }

    @Test
    fun `the title of an appointment stays inside`() {
        val news =
            told {
                val fields =
                    mapOf(
                        "appointmentId" to "$member",
                        "change" to "BOOKED",
                        "professionalId" to "$eva",
                        "clientId" to "$leo",
                        "title" to "Diabetes",
                        "startsAt" to 0L,
                        "endsAt" to 60_000L,
                        "timeZone" to "Europe/Madrid",
                        "revision" to 2L,
                        "occurredAt" to 1_000L,
                    )
                onAppointment(record("AppointmentChanged", "appointment-changed", fields))
            }
        news.people shouldBe setOf(leo, eva)
        news.body.substringAfter("\"data\":") shouldBe
            """{"appointmentId":"$member","change":"BOOKED","professionalId":"$eva","clientId":"$leo",""" +
            """"timeZone":"Europe/Madrid","startsAt":"1970-01-01T00:00:00Z","endsAt":"1970-01-01T00:01:00Z",""" +
            """"revision":2}}"""
    }

    @Test
    fun `keys follow the state of their tenant`() {
        fun status(
            status: String,
            type: String = "TenantStatusChanged",
        ) = TenantListener(keys)
            .on(record(type, "tenant-status-changed", mapOf("status" to status, "occurredAt" to 1_000L)))
        status("SUSPENDED")
        status("ACTIVE")
        status("ACTIVE", "TenantCreated")
        // Without Keycloak it is asked again, for as long as it takes.
        every { keys.follow(gym, isActive = false) } throws PlatformException(PlatformErrors.UNAVAILABLE, "Away")
        shouldThrow<DataAccessResourceFailureException> { status("SUSPENDED") }

        verify(exactly = 2) { keys.follow(gym, isActive = false) }
        verify(exactly = 1) { keys.follow(gym, isActive = true) }
        confirmVerified(keys)
    }
}
