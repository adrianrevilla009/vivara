package io.github.adrianrevilla009.vivara.notification.adapters.inbound

import io.github.adrianrevilla009.vivara.notification.application.KeepContacts
import io.github.adrianrevilla009.vivara.notification.application.PlanMessages
import io.github.adrianrevilla009.vivara.notification.domain.AppointmentChange
import io.github.adrianrevilla009.vivara.notification.domain.AppointmentNews
import io.github.adrianrevilla009.vivara.notification.domain.BookingChange
import io.github.adrianrevilla009.vivara.notification.domain.BookingId
import io.github.adrianrevilla009.vivara.notification.domain.BookingNews
import io.github.adrianrevilla009.vivara.notification.domain.ClassFacts
import io.github.adrianrevilla009.vivara.notification.domain.Reader
import io.github.adrianrevilla009.vivara.notification.domain.WaitingNews
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.messaging.AvroEventCodec
import io.github.adrianrevilla009.vivara.platform.messaging.MalformedEventException
import io.github.adrianrevilla009.vivara.platform.messaging.toEnvelope
import org.apache.avro.generic.GenericRecord
import org.apache.kafka.clients.consumer.ConsumerRecord
import org.springframework.kafka.annotation.KafkaListener
import org.springframework.stereotype.Component
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.UUID

/** Turns bookings into messages. The revision of a booking tells repeats and old news apart. */
@Component
class BookingListener(
    private val plan: PlanMessages,
) {
    private val codec = AvroEventCodec.load("events/booking-changed/v1")

    @KafkaListener(topics = [TOPIC], groupId = "notification-bookings")
    fun on(record: ConsumerRecord<String, ByteArray?>) {
        val envelope = record.toEnvelope()
        if (envelope.type != "BookingChanged") return
        val event = codec.decode(envelope.payload)
        // A change this service does not know of yet calls for no message.
        val change = BookingChange.entries.find { it.name == event.text("change") } ?: return
        val news =
            read {
                BookingNews(
                    BookingId(UUID.fromString(event.text("bookingId"))),
                    event["revision"] as Long,
                    Reader(envelope.tenantId, ActorId.parse(event.text("personId"))),
                    change,
                    ClassFacts(
                        event.text("className"),
                        event.text("place"),
                        ZoneId.of(event.text("timeZone")),
                        Instant.ofEpochMilli(event["startsAt"] as Long),
                    ),
                )
            }
        plan.hear(news)
    }

    companion object {
        const val TOPIC = "vivara.booking.booking.v1"
    }
}

/** Turns appointments into messages. */
@Component
class AppointmentListener(
    private val plan: PlanMessages,
) {
    private val codec = AvroEventCodec.load("events/appointment-changed/v1")

    @KafkaListener(topics = [TOPIC], groupId = "notification-appointments")
    fun on(record: ConsumerRecord<String, ByteArray?>) {
        val envelope = record.toEnvelope()
        if (envelope.type != "AppointmentChanged") return
        val event = codec.decode(envelope.payload)
        // A change this service does not know of yet calls for no message.
        val change = AppointmentChange.entries.find { it.name == event.text("change") } ?: return
        val news =
            read {
                AppointmentNews(
                    BookingId(UUID.fromString(event.text("appointmentId"))),
                    event["revision"] as Long,
                    listOf("professionalId", "clientId").map {
                        Reader(envelope.tenantId, ActorId.parse(event.text(it)))
                    },
                    event["changedBy"]?.let { ActorId.parse(it.toString()) },
                    change,
                    ClassFacts(
                        event.text("title"),
                        place = "",
                        ZoneId.of(event.text("timeZone")),
                        Instant.ofEpochMilli(event["startsAt"] as Long),
                    ),
                )
            }
        plan.hear(news)
    }

    companion object {
        const val TOPIC = "vivara.video-sessions.appointment.v1"
    }
}

/** Tells people that messages wait for them. */
@Component
class ConversationListener(
    private val plan: PlanMessages,
) {
    private val codec = AvroEventCodec.load("events/messages-waiting/v1")

    @KafkaListener(topics = [TOPIC], groupId = "notification-conversations")
    fun on(record: ConsumerRecord<String, ByteArray?>) {
        val envelope = record.toEnvelope()
        if (envelope.type != "MessagesWaiting") return
        val event = codec.decode(envelope.payload)
        val news =
            read {
                val person = ActorId.parse(event.text("personId"))
                val conversation = UUID.fromString(event.text("conversationId"))
                WaitingNews(
                    // The same for the same person and conversation, and nobody else's.
                    BookingId(UUID.nameUUIDFromBytes("$conversation $person".toByteArray())),
                    event["number"] as Long,
                    Reader(envelope.tenantId, person),
                    ClassFacts(
                        event.text("from"),
                        place = "",
                        ZoneOffset.UTC,
                        Instant.ofEpochMilli(event["occurredAt"] as Long) + WaitingNews.NEWS_FOR,
                    ),
                )
            }
        plan.hear(news)
    }

    companion object {
        const val TOPIC = "vivara.chat.conversation.v1"
    }
}

/** Follows who comes and goes. Only the newest event about a person counts, so repeats do no harm. */
@Component
class MembershipListener(
    private val keep: KeepContacts,
) {
    private val codec = AvroEventCodec.load("events/membership-changed/v1")

    @KafkaListener(topics = [TOPIC], groupId = "notification-members")
    fun on(record: ConsumerRecord<String, ByteArray?>) {
        val envelope = record.toEnvelope()
        if (envelope.type != "MembershipChanged") return
        val event = codec.decode(envelope.payload)
        val reader = read { Reader(envelope.tenantId, ActorId.parse(event.text("personId"))) }
        val at = Instant.ofEpochMilli(event["occurredAt"] as Long)
        keep.follow(reader, here = event.text("change") != "REMOVED", at)
    }

    companion object {
        const val TOPIC = "vivara.tenant.membership.v1"
    }
}

private fun GenericRecord.text(field: String) = get(field).toString()

private fun <T> read(fields: () -> T): T =
    runCatching(fields).getOrElse { throw MalformedEventException("The event has a field that cannot be read", it) }
