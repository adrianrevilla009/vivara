package io.github.adrianrevilla009.vivara.nutrition.adapters.outbound

import io.github.adrianrevilla009.vivara.nutrition.application.DayChanged
import io.github.adrianrevilla009.vivara.nutrition.application.DiaryEvents
import io.github.adrianrevilla009.vivara.nutrition.domain.Nutrients
import io.github.adrianrevilla009.vivara.platform.kernel.id.UuidV7
import io.github.adrianrevilla009.vivara.platform.messaging.AvroEventCodec
import io.github.adrianrevilla009.vivara.platform.outbox.Outbox
import io.github.adrianrevilla009.vivara.platform.outbox.OutboxEvent
import org.apache.avro.generic.GenericRecordBuilder
import org.springframework.stereotype.Component

/** Decimal strings by key, as every event has them. */
internal fun Nutrients.toEvent() = amounts.entries.associate { (key, amount) -> key.value to amount.toPlainString() }

/** Publishes to `vivara.nutrition.diary.v1`, keyed by person so their days stay in order. */
@Component
class OutboxDiaryEvents(
    private val outbox: Outbox,
) : DiaryEvents {
    private val codec = AvroEventCodec.load("events/diary-day-changed/v1")

    override fun changed(day: DayChanged) {
        val payload =
            GenericRecordBuilder(codec.schema)
                .set("personId", "${day.person}")
                .set("date", "${day.date}")
                .set("revision", day.revision)
                .set("entries", day.entries)
                .set("totals", day.totals.nutrients.toEvent())
                .set("incomplete", day.totals.incomplete.map { it.value })
                .set("occurredAt", day.at.toEpochMilli())
                .build()
        outbox.append(
            OutboxEvent(
                id = UuidV7.generate(),
                tenantId = day.tenant,
                stream = "nutrition.diary.v1",
                key = "${day.person}",
                type = "DiaryDayChanged",
                payload = codec.encode(payload),
            ),
        )
    }
}
