package io.github.adrianrevilla009.vivara.nutrition.domain

import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

class TotalsTest {
    private fun amounts(node: JsonNode) =
        Nutrients(node.properties().associate { (key, value) -> NutrientKey(key) to BigDecimal(value.asString()) })

    private fun entry(content: Content) =
        Entry(EntryId(UUID.randomUUID()), LocalDate.of(2026, 12, 1), Meal.LUNCH, content, Instant.EPOCH)

    private fun food(
        quantity: String,
        perBase: Nutrients,
    ) = Content.Food(FoodId(UUID(0, 1)), "Food", null, Quantity.of(BigDecimal(quantity))!!, Measure.G, perBase)

    /** The file comes from `reference_days.py`, which shares no code with us and calculates with fractions. */
    @Test
    fun `daily totals match the reference calculation`() {
        val days = JsonMapper().readTree(javaClass.getResource("/reference-days.json")!!.readText()).values().toList()

        days shouldHaveSize 40
        days.forEach { day ->
            val entries = day["entries"].values().map { entry(food(it["grams"].asString(), amounts(it["per100"]))) }
            val totals = Totals.of(entries)

            totals.nutrients shouldBe amounts(day["totals"])
            totals.incomplete.map { it.value } shouldBe day["incomplete"].values().map { it.asString() }
        }
    }

    @Test
    fun `small amounts are not lost by rounding each entry`() {
        val trace = Nutrients(mapOf(NutrientKey.PROTEIN to BigDecimal("0.004")))

        Totals.of(List(10) { entry(food("10", trace)) }).nutrients[NutrientKey.PROTEIN] shouldBe BigDecimal("0.004")
    }

    @Test
    fun `an empty day has no totals, and quick entries leave out what they do not know`() {
        Totals.of(emptyList()) shouldBe Totals(Nutrients.NONE, emptySet())

        val quick = Content.Quick.of("Pizza", mapOf(NutrientKey.ENERGY to BigDecimal("800")))!!
        val milk =
            food(
                "200",
                Nutrients(
                    mapOf(
                        NutrientKey.ENERGY to BigDecimal("61"),
                        NutrientKey.FAT to BigDecimal("3.25"),
                    ),
                ),
            )
        val totals = Totals.of(listOf(entry(quick), entry(milk)))

        totals.nutrients.amounts shouldBe
            mapOf(NutrientKey.ENERGY to BigDecimal("922"), NutrientKey.FAT to BigDecimal("6.5"))
        totals.incomplete shouldBe setOf(NutrientKey.FAT)
        Totals.of(listOf(entry(milk))).incomplete.shouldBeEmpty()
    }
}
