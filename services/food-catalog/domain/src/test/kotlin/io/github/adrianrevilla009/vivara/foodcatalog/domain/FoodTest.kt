package io.github.adrianrevilla009.vivara.foodcatalog.domain

import io.github.adrianrevilla009.vivara.platform.kernel.Outcome
import io.github.adrianrevilla009.vivara.platform.kernel.getOrNull
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.maps.shouldContainExactly
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.ValueSource
import java.math.BigDecimal

class FoodTest {
    private fun nutrition(vararg amounts: Pair<Nutrient, String>) =
        Nutrition.per100(amounts.associate { (nutrient, amount) -> nutrient to BigDecimal(amount) })

    @Test
    fun `equal amounts are kept in one spelling, unknown ones are absent`() {
        val rice =
            nutrition(
                Nutrient.ENERGY to "130.00",
                Nutrient.PROTEIN to "2.6904",
                Nutrient.FAT to "0.0",
            ).getOrNull()!!

        rice.amounts shouldContainExactly
            mapOf(
                Nutrient.ENERGY to BigDecimal("130"),
                Nutrient.PROTEIN to BigDecimal("2.69"),
                Nutrient.FAT to BigDecimal("0"),
            )
        rice[Nutrient.IRON].shouldBeNull()
    }

    @Test
    fun `values no food can have are refused`() {
        nutrition(Nutrient.ENERGY to "-1") shouldBe Outcome.failure(InvalidNutrition.NEGATIVE)
        nutrition(Nutrient.ENERGY to "951") shouldBe Outcome.failure(InvalidNutrition.TOO_HIGH)
        nutrition(Nutrient.ENERGY to "1", Nutrient.SALT to "100.1") shouldBe Outcome.failure(InvalidNutrition.TOO_HIGH)
        nutrition(Nutrient.PROTEIN to "1") shouldBe Outcome.failure(InvalidNutrition.NO_ENERGY)
        nutrition(
            Nutrient.ENERGY to "400",
            Nutrient.PROTEIN to "35",
            Nutrient.CARBOHYDRATE to "35.1",
            Nutrient.FAT to "35",
        ) shouldBe Outcome.failure(InvalidNutrition.MORE_THAN_THE_WHOLE)
    }

    @Test
    fun `the limit is part of what is allowed`() {
        val full =
            nutrition(
                Nutrient.ENERGY to "950",
                Nutrient.PROTEIN to "35",
                Nutrient.CARBOHYDRATE to "35",
                Nutrient.FAT to "35",
                Nutrient.CALCIUM to "100000",
                Nutrient.VITAMIN_D to "1000000",
            )

        full.getOrNull()?.get(Nutrient.VITAMIN_D) shouldBe BigDecimal("1000000")
    }

    @Test
    fun `nutrients are found by their key`() {
        Nutrient.entries.forEach { Nutrient.ofKey(it.key) shouldBe it }
        Nutrient.ofKey("magicG").shouldBeNull()
    }

    @ParameterizedTest
    @CsvSource(
        "8480000109262, 08480000109262",
        "012000161155, 00012000161155",
        "12000161155, 00012000161155",
        "96385074, 00000096385074",
        "18480000109269, 18480000109269",
    )
    fun `codes of every length become one number of fourteen digits`(
        text: String,
        code: String,
    ) {
        Barcode.of(text)?.value shouldBe code
    }

    @ParameterizedTest
    @ValueSource(strings = ["8480000109263", "1234567", "00000000", "848000010926A", "118480000109269", ""])
    fun `what is no trade item number is no barcode`(text: String) {
        Barcode.of(text).shouldBeNull()
    }

    @Test
    fun `a label is one line of readable text`() {
        Label.of("  Pan \n de\tmolde ")?.value shouldBe "Pan de molde"
        Label.of(" \n ").shouldBeNull()
        Label.of("a\u0000b").shouldBeNull()
        Label.of("🍎".repeat(Label.MAX_LENGTH))?.value?.length shouldBe 2 * Label.MAX_LENGTH
        Label.of("a".repeat(Label.MAX_LENGTH + 1)).shouldBeNull()
    }

    @Test
    fun `servings have a sensible size and number`() {
        val slice = Label.of("slice")!!
        listOf("0", "-1", "5000.001", "0.0004", "1e-999999999", "1e999999999").forEach {
            Serving.of(slice, BigDecimal(it)).shouldBeNull()
        }
        Serving.of(slice, BigDecimal("30.50"))?.amount shouldBe BigDecimal("30.5")
        val servings = List(Serving.LIMIT) { Serving.of(slice, Serving.MAX)!! }
        val energy = nutrition(Nutrient.ENERGY to "250").getOrNull()!!
        FoodFacts(slice, nutrition = energy, servings = servings).servings.size shouldBe Serving.LIMIT
        shouldThrow<IllegalArgumentException> { FoodFacts(slice, nutrition = energy, servings = servings + servings) }
    }

    @Test
    fun `a part is not more than its whole, apart from rounding`() {
        val energy = Nutrient.ENERGY to "100"
        val tooMuch = Outcome.failure(InvalidNutrition.PART_ABOVE_WHOLE)

        nutrition(energy, Nutrient.CARBOHYDRATE to "10", Nutrient.SUGAR to "11.1") shouldBe tooMuch
        nutrition(energy, Nutrient.FAT to "10", Nutrient.SATURATED_FAT to "11.1") shouldBe tooMuch
        nutrition(energy, Nutrient.FAT to "10", Nutrient.SATURATED_FAT to "11").getOrNull()?.amounts?.size shouldBe 3
        nutrition(energy, Nutrient.SUGAR to "50").getOrNull()?.amounts?.size shouldBe 2
        nutrition(energy, Nutrient.CARBOHYDRATE to "60", Nutrient.FIBER to "30", Nutrient.SALT to "16") shouldBe
            Outcome.failure(InvalidNutrition.MORE_THAN_THE_WHOLE)
    }

    @ParameterizedTest
    @ValueSource(strings = ["1e-999999999", "1e999999999", "0.1234567890123456789012345678901"])
    fun `numbers that cannot be written out are refused before anything is calculated`(amount: String) {
        nutrition(Nutrient.ENERGY to amount) shouldBe Outcome.failure(InvalidNutrition.UNREADABLE)
    }

    @Test
    fun `an id is a UUID, and every source names its licence`() {
        val id = "0195d3a0-0000-7000-8000-000000000001"

        "${FoodId.parse(id)}" shouldBe id
        shouldThrow<IllegalArgumentException> { FoodId.parse("1") }
        Source.entries.associate { it to it.licence } shouldContainExactly
            mapOf(
                Source.USDA to "CC0-1.0",
                Source.OPEN_FOOD_FACTS to "ODbL-1.0",
                Source.BEDCA to "LicenseRef-BEDCA",
                Source.AESAN to "LicenseRef-AESAN",
            )
    }
}
