package io.github.adrianrevilla009.vivara.reference.adapters.inbound

import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.kernel.id.UuidV7
import io.github.adrianrevilla009.vivara.platform.messaging.AvroEventCodec
import io.github.adrianrevilla009.vivara.platform.messaging.MalformedEventException
import io.github.adrianrevilla009.vivara.reference.application.ProjectItemHandler
import io.kotest.assertions.throwables.shouldThrow
import io.mockk.confirmVerified
import io.mockk.mockk
import io.mockk.verify
import org.apache.avro.generic.GenericRecordBuilder
import org.apache.kafka.clients.consumer.ConsumerRecord
import org.junit.jupiter.api.Test
import java.time.Instant

class ItemRegisteredListenerTest {
    private val project = mockk<ProjectItemHandler>(relaxed = true)
    private val listener = ItemRegisteredListener(project)
    private val codec = AvroEventCodec.load("events/item-registered/v1")
    private val eventId = UuidV7.generate()
    private val tenant = TenantId.new()
    private val itemId = UuidV7.generate().toString()

    private fun record(
        type: String = "ItemRegistered",
        itemId: String = this.itemId,
        name: String = "Mat",
    ): ConsumerRecord<String, ByteArray?> {
        val payload =
            GenericRecordBuilder(codec.schema)
                .set("itemId", itemId)
                .set("name", name)
                .set("registeredAt", 1_000L)
                .build()
        return ConsumerRecord<String, ByteArray?>("t", 0, 0, itemId, codec.encode(payload)).apply {
            mapOf("id" to "$eventId", "tenant_id" to "$tenant", "type" to type)
                .forEach { (key, value) -> headers().add(key, value.toByteArray()) }
        }
    }

    @Test
    fun `an event reaches the projection with its id and tenant`() {
        listener.on(record())

        verify {
            project.handle(
                eventId,
                match {
                    it.itemId.toString() == itemId &&
                        it.tenantId == tenant &&
                        it.name.value == "Mat" &&
                        it.registeredAt == Instant.ofEpochSecond(1)
                },
            )
        }
    }

    @Test
    fun `other event types on the stream are ignored`() {
        listener.on(record(type = "ItemRenamed"))

        confirmVerified(project)
    }

    @Test
    fun `an event that breaks the rules is malformed`() {
        shouldThrow<MalformedEventException> { listener.on(record(itemId = "7")) }
        shouldThrow<MalformedEventException> { listener.on(record(name = " ")) }
    }
}
