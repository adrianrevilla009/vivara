package io.github.adrianrevilla009.vivara.nutrition.adapters.outbound

import io.github.adrianrevilla009.vivara.nutrition.application.TargetChanged
import io.github.adrianrevilla009.vivara.nutrition.application.TargetEvents
import io.github.adrianrevilla009.vivara.platform.kernel.id.UuidV7
import io.github.adrianrevilla009.vivara.platform.messaging.AvroEventCodec
import io.github.adrianrevilla009.vivara.platform.outbox.Outbox
import io.github.adrianrevilla009.vivara.platform.outbox.OutboxEvent
import org.apache.avro.generic.GenericRecordBuilder
import org.springframework.stereotype.Component

/** Publishes to `vivara.nutrition.target.v1`, keyed by person. */
@Component
class OutboxTargetEvents(
    private val outbox: Outbox,
) : TargetEvents {
    private val codec = AvroEventCodec.load("events/target-changed/v1")

    override fun changed(target: TargetChanged) {
        val payload =
            GenericRecordBuilder(codec.schema)
                .set("personId", "${target.person}")
                .set("validFrom", "${target.from}")
                .set("revision", target.revision)
                .set("nutrients", target.goal?.nutrients?.toEvent())
                .set("occurredAt", target.at.toEpochMilli())
                .build()
        outbox.append(
            OutboxEvent(
                id = UuidV7.generate(),
                tenantId = target.tenant,
                stream = "nutrition.target.v1",
                key = "${target.person}",
                type = "TargetChanged",
                payload = codec.encode(payload),
            ),
        )
    }
}
