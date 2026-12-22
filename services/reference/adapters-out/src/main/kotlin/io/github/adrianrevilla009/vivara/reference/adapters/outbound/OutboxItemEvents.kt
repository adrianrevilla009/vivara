package io.github.adrianrevilla009.vivara.reference.adapters.outbound

import io.github.adrianrevilla009.vivara.platform.kernel.id.UuidV7
import io.github.adrianrevilla009.vivara.platform.messaging.AvroEventCodec
import io.github.adrianrevilla009.vivara.platform.outbox.Outbox
import io.github.adrianrevilla009.vivara.platform.outbox.OutboxEvent
import io.github.adrianrevilla009.vivara.reference.application.ItemEvents
import io.github.adrianrevilla009.vivara.reference.domain.ItemRegistered
import org.apache.avro.generic.GenericRecordBuilder
import org.springframework.stereotype.Component

/** Publishes to `vivara.reference.item.v1`, keyed by item so its events stay in order. */
@Component
class OutboxItemEvents(
    private val outbox: Outbox,
) : ItemEvents {
    private val codec = AvroEventCodec.load("events/item-registered/v1")

    override fun publish(event: ItemRegistered) {
        val payload =
            GenericRecordBuilder(codec.schema)
                .set("itemId", event.itemId.toString())
                .set("name", event.name.value)
                .set("registeredAt", event.registeredAt.toEpochMilli())
                .build()
        outbox.append(
            OutboxEvent(
                id = UuidV7.generate(),
                tenantId = event.tenantId,
                stream = "reference.item.v1",
                key = event.itemId.toString(),
                type = "ItemRegistered",
                payload = codec.encode(payload),
            ),
        )
    }
}
