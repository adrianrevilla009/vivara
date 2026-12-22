package io.github.adrianrevilla009.vivara.foodcatalog.adapters.inbound

import io.github.adrianrevilla009.vivara.foodcatalog.application.Batch
import io.github.adrianrevilla009.vivara.foodcatalog.application.ImportFoods
import io.github.adrianrevilla009.vivara.foodcatalog.domain.Nutrient
import io.github.adrianrevilla009.vivara.foodcatalog.domain.Source
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.messaging.AvroEventCodec
import io.github.adrianrevilla009.vivara.platform.messaging.MalformedEventException
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.apache.avro.generic.GenericRecord
import org.apache.avro.generic.GenericRecordBuilder
import org.apache.kafka.clients.consumer.ConsumerRecord
import org.junit.jupiter.api.Test
import java.math.BigDecimal
import java.time.Instant
import java.util.UUID

class FoodsLoadedListenerTest {
    private val codec = AvroEventCodec.load("events/foods-loaded/v1")
    private val batches = mutableListOf<Batch>()
    private val import = mockk<ImportFoods> { every { handle(capture(batches)) } returns 1 }
    private val listener = FoodsLoadedListener(import)
    private val foodSchema =
        codec.schema
            .getField("foods")
            .schema()
            .elementType
    private val servingSchema = foodSchema.getField("servings").schema().elementType

    private fun food(
        id: String,
        vararg changes: Pair<String, Any?>,
    ): GenericRecord {
        val serving = GenericRecordBuilder(servingSchema).set("label", "cup").set("amount", "240").build()
        val fields =
            mapOf(
                "sourceId" to id,
                "name" to "Milk",
                "brand" to "Casa",
                "barcode" to "08480000109262",
                "basis" to "ML",
                "nutrition" to mapOf("energyKcal" to "61.5", "caffeineMg" to "1"),
                "servings" to listOf(serving),
            ) + changes
        return GenericRecordBuilder(foodSchema).apply { fields.forEach { (name, value) -> set(name, value) } }.build()
    }

    private fun send(
        vararg foods: GenericRecord,
        source: String = "USDA",
        type: String = "FoodsLoaded",
        tenant: TenantId = TenantId.PLATFORM,
    ) {
        val event =
            GenericRecordBuilder(codec.schema)
                .set("source", source)
                .set("loadedAt", 1_000L)
                .set("foods", foods.toList())
                .build()
        val record = ConsumerRecord<String, ByteArray?>(FoodsLoadedListener.TOPIC, 0, 0, "1", codec.encode(event))
        mapOf("id" to "${UUID.randomUUID()}", "tenant_id" to "$tenant", "type" to type)
            .forEach { (name, value) -> record.headers().add(name, value.toByteArray()) }
        listener.on(record)
    }

    @Test
    fun `every detail arrives, a nutrient we do not know is ignored`() {
        send(food("1"))

        val batch = batches.single()
        val milk = batch.foods.getValue("1")
        batch.source shouldBe Source.USDA
        batch.loadedAt shouldBe Instant.ofEpochMilli(1_000)
        listOf(milk.name, milk.brand, milk.barcode, milk.basis).joinToString() shouldBe
            "Milk, Casa, 08480000109262, ML"
        milk.otherName shouldBe null
        milk.nutrition.amounts shouldBe mapOf(Nutrient.ENERGY to BigDecimal("61.5"))
        milk.servings.map { "${it.label} ${it.amount}" } shouldBe listOf("cup 240")
    }

    @Test
    fun `foods that break a rule are left out, the others are kept`() {
        send(
            food("bad-name", "name" to " "),
            food("bad-code", "barcode" to "123"),
            food("bad-basis", "basis" to "KG"),
            food("bad-number", "nutrition" to mapOf("energyKcal" to "lots")),
            food("no-energy", "nutrition" to emptyMap<String, String>()),
            food("id with\u0000"),
            food("x".repeat(41)),
            food("good"),
        )

        batches.single().foods.keys shouldBe setOf("good")
    }

    @Test
    fun `events nobody can use go aside, other types are skipped`() {
        shouldThrow<MalformedEventException> { send(food("1"), source = "RUMOURS") }
        shouldThrow<MalformedEventException> { send(food("1"), tenant = TenantId.new()) }
        send(food("1"), type = "LoadCompleted")

        verify(exactly = 0) { import.handle(any()) }
    }
}
