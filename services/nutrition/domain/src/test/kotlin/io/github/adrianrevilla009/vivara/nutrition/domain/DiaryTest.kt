package io.github.adrianrevilla009.vivara.nutrition.domain

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import java.math.BigDecimal

class DiaryTest {
    private fun quick(
        name: String?,
        vararg amounts: Pair<String, String>,
    ) = Content.Quick.of(name, amounts.associate { (key, amount) -> NutrientKey(key) to BigDecimal(amount) })

    @ParameterizedTest
    @ValueSource(strings = ["0", "-1", "10000.001", "0.0001", "1e-999999999", "1e999999999"])
    fun `nobody eats these amounts`(amount: String) {
        Quantity.of(BigDecimal(amount)) shouldBe null
    }

    @Test
    fun `an amount has one spelling`() {
        "${Quantity.of(BigDecimal("1.5000"))}" shouldBe "1.5"
        "${Quantity.of(BigDecimal("1e3"))}" shouldBe "1000"
        Quantity.of(BigDecimal("10000"))?.value shouldBe BigDecimal("10000")
    }

    @Test
    fun `a quick entry has energy and at most the macros`() {
        quick(" Pizza ", "energyKcal" to "800.0", "proteinG" to "30")?.name shouldBe "Pizza"
        quick(" ", "energyKcal" to "800")?.name shouldBe null
        quick(null, "energyKcal" to "0")?.nutrients shouldBe Nutrients(mapOf(NutrientKey.ENERGY to BigDecimal("0")))

        quick("No energy", "proteinG" to "30") shouldBe null
        quick("Too much", "energyKcal" to "20001") shouldBe null
        quick("Negative", "energyKcal" to "1", "fatG" to "-1") shouldBe null
        quick("Unreadable", "energyKcal" to "1e-999999999") shouldBe null
        quick("Micros", "energyKcal" to "1", "calciumMg" to "1") shouldBe null
        quick("a\u0000", "energyKcal" to "1") shouldBe null
        quick("x".repeat(201), "energyKcal" to "1") shouldBe null
    }

    @Test
    fun `nutrients have a unit and are never negative`() {
        shouldThrow<IllegalArgumentException> { NutrientKey("calcium") }
        shouldThrow<IllegalArgumentException> { Nutrients(mapOf(NutrientKey.FAT to BigDecimal("-1"))) }
        shouldThrow<IllegalArgumentException> { Nutrients(mapOf(NutrientKey.FAT to BigDecimal("1e-999999999"))) }
        "${NutrientKey.FAT}" shouldBe "fatG"
    }

    @Test
    fun `ids are read back as they are written`() {
        val text = "0195d3a0-0000-7000-8000-000000000001"
        "${EntryId.parse(text)} ${FoodId.parse(text)}" shouldBe "$text $text"
    }
}
