package io.github.adrianrevilla009.vivara.integration.adapters.inbound

import io.github.adrianrevilla009.vivara.integration.application.ManageKeys
import io.github.adrianrevilla009.vivara.integration.application.TellNews
import io.github.adrianrevilla009.vivara.integration.domain.News
import io.github.adrianrevilla009.vivara.integration.domain.Topic
import io.github.adrianrevilla009.vivara.platform.errors.PlatformErrors
import io.github.adrianrevilla009.vivara.platform.errors.PlatformException
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.messaging.AvroEventCodec
import io.github.adrianrevilla009.vivara.platform.messaging.EventEnvelope
import io.github.adrianrevilla009.vivara.platform.messaging.MalformedEventException
import io.github.adrianrevilla009.vivara.platform.messaging.toEnvelope
import org.apache.avro.generic.GenericRecord
import org.apache.kafka.clients.consumer.ConsumerRecord
import org.springframework.dao.DataAccessResourceFailureException
import org.springframework.kafka.annotation.KafkaListener
import org.springframework.stereotype.Component
import tools.jackson.databind.json.JsonMapper
import java.time.Instant

/**
 * Turns events of other services into news for the tools of a tenant. Each field is chosen here: events may gain
 * fields that nobody outside should see, and the names below are a promise to receivers.
 */
@Component
class NewsListener(
    private val tell: TellNews,
) {
    private val members = AvroEventCodec.load("events/membership-changed/v1")
    private val bookings = AvroEventCodec.load("events/booking-changed/v1")
    private val appointments = AvroEventCodec.load("events/appointment-changed/v1")
    private val json = JsonMapper()

    @KafkaListener(topics = [MEMBERS], groupId = "integration-news")
    fun onMember(record: ConsumerRecord<String, ByteArray?>) =
        hear(record, "MembershipChanged", Topic.MEMBER, members) {
            texts("memberId", "personId", "change", "role")
        }

    @KafkaListener(topics = [BOOKINGS], groupId = "integration-news")
    fun onBooking(record: ConsumerRecord<String, ByteArray?>) =
        hear(record, "BookingChanged", Topic.BOOKING, bookings) {
            texts("bookingId", "change", "status", "personId", "classId", "className", "place", "timeZone") +
                times("startsAt", "endsAt") + ("revision" to get("revision"))
        }

    /** Without its title, which can say something about the health of a person. */
    @KafkaListener(topics = [APPOINTMENTS], groupId = "integration-news")
    fun onAppointment(record: ConsumerRecord<String, ByteArray?>) =
        hear(record, "AppointmentChanged", Topic.APPOINTMENT, appointments) {
            texts("appointmentId", "change", "professionalId", "clientId", "timeZone") +
                times("startsAt", "endsAt") + ("revision" to get("revision"))
        }

    private fun hear(
        record: ConsumerRecord<String, ByteArray?>,
        type: String,
        topic: Topic,
        codec: AvroEventCodec,
        data: GenericRecord.() -> Map<String, Any?>,
    ) {
        val envelope = record.toEnvelope()
        if (envelope.type != type) return
        val news =
            read {
                val event = codec.decode(envelope.payload)
                val fields = event.data()
                News(envelope.id, topic, body(envelope, event, topic, fields), fields.people())
            }
        tell.hear(envelope.tenantId, news)
    }

    private fun body(
        envelope: EventEnvelope,
        event: GenericRecord,
        topic: Topic,
        data: Map<String, Any?>,
    ): String =
        json.writeValueAsString(
            linkedMapOf(
                "id" to "${envelope.id}",
                "type" to topic.key,
                "timestamp" to "${event.time("occurredAt")}",
                "tenantId" to "${envelope.tenantId}",
                "data" to data,
            ),
        )

    private fun GenericRecord.texts(vararg names: String): Map<String, Any?> = names.associateWith { "${get(it)}" }

    private fun GenericRecord.times(vararg names: String): Map<String, Any?> = names.associateWith { "${time(it)}" }

    private fun GenericRecord.time(name: String): Instant = Instant.ofEpochMilli(get(name) as Long)

    private fun Map<String, Any?>.people(): Set<ActorId> =
        PEOPLE.mapNotNull { this[it] }.map { ActorId.parse("$it") }.toSet()

    companion object {
        const val MEMBERS = "vivara.tenant.membership.v1"
        const val BOOKINGS = "vivara.booking.booking.v1"
        const val APPOINTMENTS = "vivara.video-sessions.appointment.v1"
        private val PEOPLE = listOf("personId", "professionalId", "clientId")
    }
}

/** Keys of a suspended tenant open nothing. */
@Component
class TenantListener(
    private val keys: ManageKeys,
) {
    private val codec = AvroEventCodec.load("events/tenant-status-changed/v1")

    @KafkaListener(topics = [TOPIC], groupId = "integration-tenants")
    fun on(record: ConsumerRecord<String, ByteArray?>) {
        val envelope = record.toEnvelope()
        if (envelope.type != "TenantStatusChanged") return
        val status = read { "${codec.decode(envelope.payload)["status"]}" }
        try {
            keys.follow(envelope.tenantId, isActive = status == "ACTIVE")
        } catch (failure: PlatformException) {
            if (failure.code != PlatformErrors.UNAVAILABLE) throw failure
            // Waits like for a database that is away: set aside, the keys would go on working.
            throw DataAccessResourceFailureException("Keys cannot be brought in step now", failure)
        }
    }

    companion object {
        const val TOPIC = "vivara.tenant.tenant.v1"
    }
}

private fun <T> read(fields: () -> T): T =
    runCatching(fields).getOrElse { throw MalformedEventException("The event has a field that cannot be read", it) }
