package io.github.adrianrevilla009.vivara.notification.adapters.inbound

import io.github.adrianrevilla009.vivara.notification.application.KeepContacts
import io.github.adrianrevilla009.vivara.notification.application.PlanMessages
import io.github.adrianrevilla009.vivara.notification.application.SendMessages
import io.github.adrianrevilla009.vivara.notification.domain.BookingChange
import io.github.adrianrevilla009.vivara.notification.domain.BookingId
import io.github.adrianrevilla009.vivara.notification.domain.BookingNews
import io.github.adrianrevilla009.vivara.notification.domain.Channel
import io.github.adrianrevilla009.vivara.notification.domain.ClassFacts
import io.github.adrianrevilla009.vivara.notification.domain.Reader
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
import java.time.Instant
import java.time.ZoneId

class ListenersTest {
    private val plan = mockk<PlanMessages>(relaxed = true)
    private val keep = mockk<KeepContacts>(relaxed = true)
    private val bookings = BookingListener(plan)
    private val members = MembershipListener(keep)
    private val reader = Reader(TenantId.new(), ActorId.new())
    private val booking = BookingId(UuidV7.generate())

    private fun record(
        type: String,
        payload: ByteArray,
    ) = ConsumerRecord<String, ByteArray?>("t", 0, 0, "k", payload).apply {
        mapOf("id" to "${UuidV7.generate()}", "tenant_id" to "${reader.tenant}", "type" to type)
            .forEach { (key, value) -> headers().add(key, value.toByteArray()) }
    }

    private fun changed(
        change: String,
        zone: String = "Europe/Madrid",
        type: String = "BookingChanged",
    ): ConsumerRecord<String, ByteArray?> {
        val codec = AvroEventCodec.load("events/booking-changed/v1")
        val event =
            GenericRecordBuilder(codec.schema)
                .set("bookingId", "$booking")
                .set("revision", 2L)
                .set("change", change)
                .set("status", "BOOKED")
                .set("personId", "${reader.person}")
                .set("classId", "${UuidV7.generate()}")
                .set("className", "Yoga")
                .set("place", "Centro")
                .set("timeZone", zone)
                .set("startsAt", 1_000L)
                .set("endsAt", 2_000L)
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
                .set("personId", "${reader.person}")
                .set("change", change)
                .set("role", "CLIENT")
                .set("occurredAt", 1L)
                .build()
        return record(type, codec.encode(event))
    }

    @Test
    fun `bookings become news`() {
        bookings.on(changed("SOMETHING_NEW"))
        bookings.on(changed("BOOKED", type = "SomethingElse"))
        confirmVerified(plan)

        bookings.on(changed("PROMOTED"))

        val about = ClassFacts("Yoga", "Centro", ZoneId.of("Europe/Madrid"), Instant.ofEpochSecond(1))
        verify { plan.hear(BookingNews(booking, 2, reader, BookingChange.PROMOTED, about)) }
        shouldThrow<MalformedEventException> { bookings.on(changed("BOOKED", zone = "Nowhere/Town")) }
    }

    @Test
    fun `the service hears who comes and who leaves`() {
        members.on(member("REMOVED", type = "SomethingElse"))
        confirmVerified(keep)

        members.on(member("JOINED"))
        verify { keep.follow(reader, true, Instant.ofEpochMilli(1)) }
        members.on(member("REMOVED"))
        verify { keep.follow(reader, false, Instant.ofEpochMilli(1)) }
    }

    @Test
    fun `each channel is emptied before its turn ends`() {
        val send = mockk<SendMessages>(relaxed = true)
        every { send.sendDue(Channel.EMAIL) } returnsMany listOf(SendMessages.BATCH, 3)
        every { send.sendDue(Channel.PUSH) } returns 0
        val schedule = SendingSchedule(send)

        schedule.mails()
        schedule.pushes()
        schedule.forgetOld()

        verify(exactly = 2) { send.sendDue(Channel.EMAIL) }
        verify(exactly = 1) { send.sendDue(Channel.PUSH) }
        verify { send.forgetOld() }
    }
}
