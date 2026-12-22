package io.github.adrianrevilla009.vivara.dataloader.adapters.outbound

import io.github.adrianrevilla009.vivara.dataloader.application.FoodEvents
import io.github.adrianrevilla009.vivara.dataloader.domain.LoadedFood
import io.github.adrianrevilla009.vivara.dataloader.domain.Source
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.kernel.id.UuidV7
import io.github.adrianrevilla009.vivara.platform.messaging.AvroEventCodec
import io.github.adrianrevilla009.vivara.platform.outbox.Outbox
import io.github.adrianrevilla009.vivara.platform.outbox.OutboxEvent
import org.apache.avro.generic.GenericRecord
import org.apache.avro.generic.GenericRecordBuilder
import org.springframework.stereotype.Component
import java.time.Instant

/** Publishes to `vivara.data-loader.foods.v1`. Batches need no order, so each has its own key. */
@Component
class OutboxFoodEvents(
    private val outbox: Outbox,
) : FoodEvents {
    private val codec = AvroEventCodec.load("events/foods-loaded/v1")
    private val foodSchema =
        codec.schema
            .getField("foods")
            .schema()
            .elementType
    private val servingSchema = foodSchema.getField("servings").schema().elementType

    override fun loaded(
        source: Source,
        loadedAt: Instant,
        foods: List<LoadedFood>,
    ) {
        val payload =
            GenericRecordBuilder(codec.schema)
                .set("source", source.name)
                .set("loadedAt", loadedAt.toEpochMilli())
                .set("foods", foods.map { it.toRecord() })
                .build()
        val id = UuidV7.generate()
        outbox.append(OutboxEvent(id, TenantId.PLATFORM, STREAM, "$id", codec.schema.name, codec.encode(payload)))
    }

    private fun LoadedFood.toRecord(): GenericRecord =
        GenericRecordBuilder(foodSchema)
            .set("sourceId", sourceId)
            .set("name", name)
            .set("otherName", otherName)
            .set("brand", brand)
            .set("barcode", barcode)
            .set("basis", basis.name)
            .set("nutrition", nutrition.entries.associate { (key, amount) -> key.value to amount.toPlainString() })
            .set(
                "servings",
                portions.map {
                    GenericRecordBuilder(servingSchema)
                        .set("label", it.label)
                        .set("amount", it.amount.toPlainString())
                        .build()
                },
            ).build()

    private companion object {
        const val STREAM = "data-loader.foods.v1"
    }
}
