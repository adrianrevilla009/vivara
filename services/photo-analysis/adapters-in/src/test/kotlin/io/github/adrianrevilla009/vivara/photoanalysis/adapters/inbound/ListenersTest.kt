package io.github.adrianrevilla009.vivara.photoanalysis.adapters.inbound

import io.github.adrianrevilla009.vivara.photoanalysis.application.FollowOthers
import io.github.adrianrevilla009.vivara.photoanalysis.application.ReadFood
import io.github.adrianrevilla009.vivara.photoanalysis.domain.Plan
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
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
import java.util.UUID

class ListenersTest {
    private val follow = mockk<FollowOthers>(relaxed = true)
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
        ConsentListener(follow).on(record(type, schema, tenant, fields))
    }

    private fun plan(
        type: String = "EntitlementsChanged",
        plan: String = "GROWTH",
    ) {
        val fields = mapOf("plan" to plan, "occurredAt" to 1_000L)
        PlanListener(follow).on(record(type, "entitlements-changed", gym, fields))
    }

    @Test
    fun `the answer about health data is remembered with its time`() {
        answer("ConsentGranted")
        answer("ConsentWithdrawn")

        verify { follow.consent(person, 3, at) }
        verify { follow.consent(person, null, at) }
    }

    @Test
    fun `other purposes and other events are none of our business`() {
        answer("ConsentGranted", purpose = "MARKETING")
        answer("UserRegistered")
        plan(type = "TenantCreated")

        confirmVerified(follow)
    }

    @Test
    fun `an event nobody can use goes aside`() {
        shouldThrow<MalformedEventException> { answer("ConsentGranted", personId = "somebody") }
        shouldThrow<MalformedEventException> { answer("ConsentGranted", tenant = TenantId.new()) }
        shouldThrow<MalformedEventException> { plan(plan = "GOLD") }

        confirmVerified(follow)
    }

    @Test
    fun `the plan of a tenant is remembered`() {
        plan()

        verify { follow.plan(gym, Plan.GROWTH, at) }
    }

    @Test
    fun `questions are handed on until none waits`() {
        val read = mockk<ReadFood> { every { readDue() } returnsMany listOf(5, 1, 0) }
        every { read.forgetOld() } returnsMany listOf(0, 2)
        val schedule = ReadingSchedule(read)

        schedule.readDue()
        repeat(2) { schedule.forgetOld() }

        verify(exactly = 3) { read.readDue() }
        verify(exactly = 2) { read.forgetOld() }
    }
}
