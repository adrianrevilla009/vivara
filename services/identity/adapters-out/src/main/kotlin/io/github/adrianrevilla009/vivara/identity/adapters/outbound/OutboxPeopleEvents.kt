package io.github.adrianrevilla009.vivara.identity.adapters.outbound

import io.github.adrianrevilla009.vivara.identity.application.PeopleEvents
import io.github.adrianrevilla009.vivara.identity.domain.Decision
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.kernel.id.UuidV7
import io.github.adrianrevilla009.vivara.platform.kernel.time.TimeSource
import io.github.adrianrevilla009.vivara.platform.messaging.AvroEventCodec
import io.github.adrianrevilla009.vivara.platform.outbox.Outbox
import io.github.adrianrevilla009.vivara.platform.outbox.OutboxEvent
import org.apache.avro.generic.GenericRecordBuilder
import org.springframework.stereotype.Component

/** Keyed by person, so what one person decides stays in order. */
@Component
class OutboxPeopleEvents(
    private val outbox: Outbox,
) : PeopleEvents {
    private val time = TimeSource.system()
    private val registered = AvroEventCodec.load("events/user-registered/v1")
    private val granted = AvroEventCodec.load("events/consent-granted/v1")
    private val withdrawn = AvroEventCodec.load("events/consent-withdrawn/v1")

    override fun registered(person: ActorId) = publish(registered, person, time.now().toEpochMilli())

    override fun decided(decision: Decision) =
        publish(
            if (decision.granted) granted else withdrawn,
            decision.person,
            decision.at.toEpochMilli(),
            "purpose" to decision.purpose.name,
            "version" to decision.version.value,
        )

    private fun publish(
        codec: AvroEventCodec,
        person: ActorId,
        occurredAt: Long,
        vararg fields: Pair<String, Any>,
    ) {
        val payload = GenericRecordBuilder(codec.schema).set("personId", "$person").set("occurredAt", occurredAt)
        fields.forEach { (name, value) -> payload.set(name, value) }
        val bytes = codec.encode(payload.build())
        val event = OutboxEvent(UuidV7.generate(), TenantId.PLATFORM, STREAM, "$person", codec.schema.name, bytes)
        outbox.append(event)
    }

    private companion object {
        const val STREAM = "identity.user.v1"
    }
}
