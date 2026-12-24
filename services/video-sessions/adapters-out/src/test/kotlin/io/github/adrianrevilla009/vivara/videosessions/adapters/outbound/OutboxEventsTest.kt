package io.github.adrianrevilla009.vivara.videosessions.adapters.outbound

import io.github.adrianrevilla009.vivara.platform.kernel.context.Actor
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.kernel.id.UuidV7
import io.github.adrianrevilla009.vivara.platform.messaging.AvroEventCodec
import io.github.adrianrevilla009.vivara.platform.outbox.Outbox
import io.github.adrianrevilla009.vivara.platform.outbox.OutboxEvent
import io.github.adrianrevilla009.vivara.videosessions.domain.Appointment
import io.github.adrianrevilla009.vivara.videosessions.domain.AppointmentId
import io.github.adrianrevilla009.vivara.videosessions.domain.Change
import io.github.adrianrevilla009.vivara.videosessions.domain.Label
import io.github.adrianrevilla009.vivara.videosessions.domain.Person
import io.github.adrianrevilla009.vivara.videosessions.domain.Status
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.mockk.every
import io.mockk.mockk
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.ZoneId

class OutboxEventsTest {
    private val sent = mutableListOf<OutboxEvent>()
    private val outbox = mockk<Outbox> { every { append(capture(sent)) } returns Unit }
    private val gym = TenantId.new()
    private val at = Instant.parse("2027-01-11T09:00:00Z")
    private val eva = Person(ActorId.new(), label("Eva"))
    private val leo = Person(ActorId.new(), label("Leo"))
    private val appointment =
        Appointment(
            AppointmentId(UuidV7.generate()),
            eva,
            leo,
            label("Nutrition"),
            ZoneId.of("Europe/Madrid"),
            at,
            at.plusSeconds(1_800),
            emptyList(),
            Status.CANCELLED,
            2,
        )

    private fun label(text: String) = checkNotNull(Label.of(text))

    @Test
    fun `a change says who meets when, and who changed it if anybody did`() {
        val events = OutboxAppointmentEvents(outbox)
        listOf(leo.id, null).forEach { events.changed(gym, appointment, Change.CANCELLED, it, at) }

        sent.map { listOf(it.tenantId, it.stream, it.key, it.type) }.distinct() shouldBe
            listOf(listOf(gym, "video-sessions.appointment.v1", "${appointment.id}", "AppointmentChanged"))
        val decoded = sent.map { AvroEventCodec.load("events/appointment-changed/v1").decode(it.payload) }
        decoded.map { it["changedBy"]?.toString() } shouldBe listOf("${leo.id}", null)
        val fields = listOf("change", "revision", "professionalId", "clientId", "title", "timeZone", "startsAt")
        fields.map { "${decoded.first()[it]}" } shouldBe
            listOf("CANCELLED", "2", "${eva.id}", "${leo.id}", "Nutrition", "Europe/Madrid", "${at.toEpochMilli()}")
    }

    @Test
    fun `reading health data leaves a trace for the audit`() {
        PlatformPorts().accessLog(outbox).read(gym, Actor.User(eva.id), "note", appointment.id, leo.id)

        sent.single().tenantId shouldBe gym
        sent.single().type shouldBe "AuditRecorded"
        val said = "${AvroEventCodec.load("platform-audit/audit-recorded/v1").decode(sent.single().payload)}"
        listOf("${eva.id}", "note.read", "${appointment.id}", "${leo.id}", "ACCESS").forEach { said shouldContain it }
    }
}
