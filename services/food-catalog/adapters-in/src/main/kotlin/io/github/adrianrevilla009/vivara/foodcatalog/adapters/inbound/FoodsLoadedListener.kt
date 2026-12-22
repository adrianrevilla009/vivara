package io.github.adrianrevilla009.vivara.foodcatalog.adapters.inbound

import io.github.adrianrevilla009.vivara.foodcatalog.application.Batch
import io.github.adrianrevilla009.vivara.foodcatalog.application.ImportFoods
import io.github.adrianrevilla009.vivara.foodcatalog.domain.Barcode
import io.github.adrianrevilla009.vivara.foodcatalog.domain.Basis
import io.github.adrianrevilla009.vivara.foodcatalog.domain.FoodFacts
import io.github.adrianrevilla009.vivara.foodcatalog.domain.Label
import io.github.adrianrevilla009.vivara.foodcatalog.domain.Nutrient
import io.github.adrianrevilla009.vivara.foodcatalog.domain.Nutrition
import io.github.adrianrevilla009.vivara.foodcatalog.domain.Serving
import io.github.adrianrevilla009.vivara.foodcatalog.domain.Source
import io.github.adrianrevilla009.vivara.platform.kernel.getOrNull
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.messaging.AvroEventCodec
import io.github.adrianrevilla009.vivara.platform.messaging.MalformedEventException
import io.github.adrianrevilla009.vivara.platform.messaging.toEnvelope
import org.apache.avro.generic.GenericRecord
import org.apache.kafka.clients.consumer.ConsumerRecord
import org.slf4j.LoggerFactory
import org.springframework.kafka.annotation.KafkaListener
import org.springframework.stereotype.Component
import java.math.BigDecimal
import java.time.Instant

/** Takes the batches of the data loader. A food that breaks our rules is left out, the others are kept. */
@Component
class FoodsLoadedListener(
    private val import: ImportFoods,
) {
    private val codec = AvroEventCodec.load("events/foods-loaded/v1")
    private val log = LoggerFactory.getLogger(javaClass)

    @KafkaListener(topics = [TOPIC], groupId = "food-catalog-import")
    fun on(record: ConsumerRecord<String, ByteArray?>) {
        val envelope = record.toEnvelope()
        if (envelope.type != "FoodsLoaded") return // a newer producer may add event types to the stream
        if (envelope.tenantId != TenantId.PLATFORM) throw MalformedEventException("Global foods belong to the platform")
        val event = codec.decode(envelope.payload)
        val name = event.text("source")
        val source =
            Source.entries.find { it.name == name } ?: throw MalformedEventException("There is no source '$name'")
        val foods = event.records("foods").associate { it.text("sourceId") to it.toFacts() }
        val valid =
            foods
                .mapNotNull { (id, facts) ->
                    facts?.takeIf { SOURCE_ID.matches(id) }?.let { id to it }
                }.toMap()
        if (valid.size < foods.size) {
            log.warn(
                "Left out {} foods of {} that are not valid: {}",
                foods.size - valid.size,
                name,
                foods.keys - valid.keys,
            )
        }
        import.handle(Batch(source, Instant.ofEpochMilli(event.get("loadedAt") as Long), valid))
    }

    /** Null when any part of it is not valid. */
    private fun GenericRecord.toFacts(): FoodFacts? =
        try {
            FoodFacts(
                name = valid(Label.of(text("name"))),
                otherName = optional("otherName")?.let { valid(Label.of(it)) },
                brand = optional("brand")?.let { valid(Label.of(it)) },
                barcode = optional("barcode")?.let { valid(Barcode.of(it)) },
                basis = Basis.valueOf(text("basis")),
                nutrition = valid(Nutrition.per100(amounts()).getOrNull()),
                servings =
                    records("servings").map {
                        valid(Serving.of(valid(Label.of(it.text("label"))), BigDecimal(it.text("amount"))))
                    },
            )
        } catch (_: IllegalArgumentException) {
            null
        }

    /** A nutrient this version does not know is no reason to refuse the food. */
    private fun GenericRecord.amounts(): Map<Nutrient, BigDecimal> =
        (get("nutrition") as Map<*, *>)
            .mapNotNull { (key, amount) -> Nutrient.ofKey("$key")?.let { it to BigDecimal("$amount") } }
            .toMap()

    private fun <T : Any> valid(value: T?): T = requireNotNull(value)

    private fun GenericRecord.text(field: String) = get(field).toString()

    private fun GenericRecord.optional(field: String) = get(field)?.toString()

    private fun GenericRecord.records(field: String) = (get(field) as List<*>).map { it as GenericRecord }

    companion object {
        const val TOPIC = "vivara.data-loader.foods.v1"

        /** Printable and short enough for the index. */
        private val SOURCE_ID = Regex("^[!-~]{1,40}$")
    }
}
