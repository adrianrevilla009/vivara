package io.github.adrianrevilla009.vivara.audit.adapters.inbound

import io.github.adrianrevilla009.vivara.audit.application.AuditLog
import io.github.adrianrevilla009.vivara.audit.domain.ActorType
import io.github.adrianrevilla009.vivara.audit.domain.AuditEntry
import io.github.adrianrevilla009.vivara.audit.domain.Category
import io.github.adrianrevilla009.vivara.audit.domain.RecordedActor
import io.github.adrianrevilla009.vivara.audit.domain.Target
import io.github.adrianrevilla009.vivara.platform.messaging.AvroEventCodec
import io.github.adrianrevilla009.vivara.platform.messaging.MalformedEventException
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.runs
import io.mockk.slot
import io.mockk.verify
import org.apache.avro.generic.GenericData
import org.apache.avro.generic.GenericRecordBuilder
import org.apache.kafka.clients.consumer.ConsumerRecord
import org.junit.jupiter.api.Test
import java.time.Instant
import java.util.UUID

class AuditRecordedListenerTest {
    private val log = mockk<AuditLog>()
    private val listener = AuditRecordedListener(log)

    private fun record(
        type: String,
        payload: ByteArray = "not an entry".toByteArray(),
    ) = ConsumerRecord<String, ByteArray?>(AuditRecordedListener.TOPIC, 0, 0, "key", payload).apply {
        mapOf("id" to UUID.randomUUID(), "tenant_id" to UUID.randomUUID(), "type" to type)
            .forEach { (name, value) -> headers().add(name, "$value".toByteArray()) }
    }

    @Test
    fun `event types of a newer producer are skipped, broken entries are not`() {
        listener.on(record("SomethingNew"))
        shouldThrow<MalformedEventException> { listener.on(record("AuditRecorded")) }

        verify(exactly = 0) { log.append(any()) }
    }

    @Test
    fun `an entry is stored under the id of its event`() {
        val schema = AvroEventCodec.load("events/audit-recorded/v1").schema
        val entry =
            GenericRecordBuilder(schema)
                .set("category", GenericData.EnumSymbol(schema.getField("category").schema(), "ACCESS"))
                .set("actorType", GenericData.EnumSymbol(schema.getField("actorType").schema(), "SERVICE"))
                .set("actorId", "billing")
                .set("action", "invoice.read")
                .set("targetType", "invoice")
                .set("targetId", "i-1")
                .set("details", mapOf("format" to "pdf"))
                .set("occurredAt", 1_000L)
                .build()
        val event = record("AuditRecorded", AvroEventCodec.load("events/audit-recorded/v1").encode(entry))
        every { log.append(any()) } just runs

        listener.on(event)

        val stored = slot<AuditEntry>().also { verify { log.append(capture(it)) } }.captured
        stored.id.toString() shouldBe
            event
                .headers()
                .lastHeader("id")
                .value()
                .decodeToString()
        stored.tenantId.toString() shouldBe
            event
                .headers()
                .lastHeader("tenant_id")
                .value()
                .decodeToString()
        stored.category shouldBe Category.ACCESS
        stored.actor shouldBe RecordedActor(ActorType.SERVICE, "billing")
        stored.action shouldBe "invoice.read"
        stored.target shouldBe Target("invoice", "i-1")
        stored.details shouldBe mapOf("format" to "pdf")
        stored.occurredAt shouldBe Instant.ofEpochSecond(1)
    }
}
