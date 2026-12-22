package io.github.adrianrevilla009.vivara.reference.adapters.inbound

import io.github.adrianrevilla009.vivara.platform.kernel.Outcome
import io.github.adrianrevilla009.vivara.platform.messaging.AvroEventCodec
import io.github.adrianrevilla009.vivara.platform.messaging.EventEnvelope
import io.github.adrianrevilla009.vivara.platform.messaging.MalformedEventException
import io.github.adrianrevilla009.vivara.platform.messaging.toEnvelope
import io.github.adrianrevilla009.vivara.reference.application.ProjectItemHandler
import io.github.adrianrevilla009.vivara.reference.domain.ItemId
import io.github.adrianrevilla009.vivara.reference.domain.ItemName
import io.github.adrianrevilla009.vivara.reference.domain.ItemRegistered
import org.apache.avro.generic.GenericRecord
import org.apache.kafka.clients.consumer.ConsumerRecord
import org.springframework.kafka.annotation.KafkaListener
import org.springframework.stereotype.Component
import java.time.Instant

/** Feeds `ItemRegistered` events to the list projection. */
@Component
class ItemRegisteredListener(
    private val project: ProjectItemHandler,
) {
    private val codec = AvroEventCodec.load("events/item-registered/v1")

    @KafkaListener(topics = [TOPIC], groupId = "reference-item-view")
    fun on(record: ConsumerRecord<String, ByteArray?>) {
        val envelope = record.toEnvelope()
        if (envelope.type != "ItemRegistered") return // a newer producer may add event types to the stream
        project.handle(envelope.id, codec.decode(envelope.payload).toEvent(envelope))
    }

    private fun GenericRecord.toEvent(envelope: EventEnvelope): ItemRegistered {
        val name = ItemName.of(get("name").toString())
        if (name !is Outcome.Success) throw MalformedEventException("The item name is not valid")
        return ItemRegistered(
            itemId = itemId(),
            tenantId = envelope.tenantId,
            name = name.value,
            registeredAt = Instant.ofEpochMilli(get("registeredAt") as Long),
        )
    }

    private fun GenericRecord.itemId() =
        try {
            ItemId.parse(get("itemId").toString())
        } catch (failure: IllegalArgumentException) {
            throw MalformedEventException("The item id is not a UUID", failure)
        }

    companion object {
        const val TOPIC = "vivara.reference.item.v1"
    }
}
