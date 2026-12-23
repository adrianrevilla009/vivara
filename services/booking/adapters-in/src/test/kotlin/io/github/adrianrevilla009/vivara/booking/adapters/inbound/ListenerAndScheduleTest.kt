package io.github.adrianrevilla009.vivara.booking.adapters.inbound

import io.github.adrianrevilla009.vivara.booking.application.BookClasses
import io.github.adrianrevilla009.vivara.booking.application.PlanClasses
import io.github.adrianrevilla009.vivara.booking.application.Work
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

class ListenerAndScheduleTest {
    private val book = mockk<BookClasses>(relaxed = true)
    private val listener = MembershipListener(book)
    private val codec = AvroEventCodec.load("events/membership-changed/v1")
    private val tenant = TenantId.new()
    private val person = ActorId.new()

    private fun record(
        change: String,
        person: String = "${this.person}",
        type: String = "MembershipChanged",
    ): ConsumerRecord<String, ByteArray?> {
        val event =
            GenericRecordBuilder(codec.schema)
                .set("memberId", "${UuidV7.generate()}")
                .set("personId", person)
                .set("change", change)
                .set("role", "CLIENT")
                .set("occurredAt", 1L)
                .build()
        return ConsumerRecord<String, ByteArray?>("t", 0, 0, person, codec.encode(event)).apply {
            mapOf("id" to "${UuidV7.generate()}", "tenant_id" to "$tenant", "type" to type)
                .forEach { (key, value) -> headers().add(key, value.toByteArray()) }
        }
    }

    @Test
    fun `the service hears who comes and who leaves`() {
        val at = Instant.ofEpochMilli(1)
        listener.on(record("REMOVED", type = "SomethingElse"))
        confirmVerified(book)

        listener.on(record("JOINED"))
        verify { book.follow(tenant, person, true, at) }
        listener.on(record("REMOVED"))
        verify { book.follow(tenant, person, false, at) }
        shouldThrow<MalformedEventException> { listener.on(record("REMOVED", person = "7")) }
    }

    @Test
    fun `trouble with one tenant does not stop the others`() {
        val plan = mockk<PlanClasses>()
        val work = mockk<Work>()
        val other = TenantId.new()
        every { work.tenantsWithWeeklyClasses() } returns listOf(tenant, other)
        every { plan.planAhead(tenant) } throws IllegalStateException("no")
        every { plan.planAhead(other) } returns Unit

        PlanningSchedule(work, plan).planAhead()

        verify { plan.planAhead(other) }
    }
}
