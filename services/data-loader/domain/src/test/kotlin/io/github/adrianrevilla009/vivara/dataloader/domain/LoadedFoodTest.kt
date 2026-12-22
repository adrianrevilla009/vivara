package io.github.adrianrevilla009.vivara.dataloader.domain

import io.github.adrianrevilla009.vivara.platform.kernel.Outcome
import io.github.adrianrevilla009.vivara.platform.kernel.getOrNull
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import java.math.BigDecimal

class LoadedFoodTest {
    private fun amounts(text: String) =
        text.split(' ').associate { NutrientKey(it.substringBefore('=')) to BigDecimal(it.substringAfter('=')) }

    private fun record(
        nutrition: String = "energyKcal=100",
        name: String? = "Milk",
    ) = SourceRecord("1", 7, name, nutrition = amounts(nutrition))

    @Test
    fun `a good record becomes a food in one spelling`() {
        val food =
            LoadedFood
                .of(
                    record("energyKcal=61.50 calciumMg=113.00049").copy(
                        name = " Whole \t milk\u0000 ",
                        otherName = "Leche entera",
                        brand = "Casa",
                        barcode = "8480000109262",
                        basis = Basis.ML,
                        portions = listOf(Portion("1 cup", BigDecimal("240.0"))),
                    ),
                ).getOrNull()!!

        food.name shouldBe "Whole milk"
        food.otherName shouldBe "Leche entera"
        food.barcode shouldBe "08480000109262"
        food.edition shouldBe 7
        food.nutrition shouldBe
            mapOf(NutrientKey.ENERGY to BigDecimal("61.5"), NutrientKey("calciumMg") to BigDecimal("113"))
        food.portions shouldBe listOf(Portion("1 cup", BigDecimal("240")))
    }

    @ParameterizedTest
    @CsvSource(
        "NO_ENERGY, proteinG=1",
        "IMPOSSIBLE_AMOUNT, energyKcal=951",
        "IMPOSSIBLE_AMOUNT, energyKcal=-1",
        "IMPOSSIBLE_AMOUNT, energyKcal=1e-999999999",
        "IMPOSSIBLE_AMOUNT, energyKcal=1 saltG=100.1",
        "IMPOSSIBLE_AMOUNT, energyKcal=1 calciumMg=100001",
        "IMPOSSIBLE_AMOUNT, energyKcal=1 vitaminDUg=1000001",
        "PART_ABOVE_WHOLE, energyKcal=1 carbohydrateG=5 sugarG=6.1",
        "PART_ABOVE_WHOLE, energyKcal=1 fatG=5 saturatedFatG=6.1",
        "MORE_THAN_THE_WHOLE, energyKcal=1 proteinG=50 carbohydrateG=30 fatG=20 fiberG=5 saltG=0.1",
    )
    fun `a record with values no food can have is refused with the reason`(
        defect: Defect,
        nutrition: String,
    ) {
        LoadedFood.of(record(nutrition)) shouldBe Outcome.failure(defect)
    }

    @Test
    fun `limits and rounding are allowed`() {
        listOf(
            "energyKcal=950",
            "energyKcal=1 carbohydrateG=5 sugarG=6",
            "energyKcal=1 sugarG=6",
            "energyKcal=1 proteinG=50 carbohydrateG=30 fatG=25",
        ).forEach { LoadedFood.of(record(it)).getOrNull()?.sourceId shouldBe "1" }
    }

    @Test
    fun `a food needs a name, and one that is too long is cut`() {
        listOf(null, " ", "\u0000").forEach {
            LoadedFood.of(record(name = it)) shouldBe Outcome.failure(Defect.NO_NAME)
        }
        LoadedFood.of(record(name = "🍎".repeat(201))).getOrNull()?.name shouldBe "🍎".repeat(200)
    }

    @Test
    fun `a food needs an id that the catalog can store`() {
        listOf("", "a b", "a\u0000", "x".repeat(41)).forEach {
            LoadedFood.of(record().copy(sourceId = it)) shouldBe Outcome.failure(Defect.NO_ID)
        }
    }

    @Test
    fun `details that are wrong are left out, the food stays`() {
        val portions =
            listOf("0", "5000.1", "1e-999999999").map { Portion("cup", BigDecimal(it)) } +
                Portion(" ", BigDecimal.ONE) +
                List(12) { Portion("piece $it", BigDecimal.ONE) }
        val food =
            LoadedFood.of(record().copy(brand = " ", barcode = "8480000109263", portions = portions)).getOrNull()!!

        food.brand shouldBe null
        food.barcode shouldBe null
        food.portions.map { it.label } shouldBe List(10) { "piece $it" }
    }

    @ParameterizedTest
    @CsvSource(
        "' 012000161155 ', 00012000161155",
        "96385074, 00000096385074",
        "00000000,",
        "1234567,",
        "84800001A9262,",
    )
    fun `codes with a right check digit get fourteen digits`(
        text: String,
        code: String?,
    ) {
        gtin14(text) shouldBe code
    }

    @Test
    fun `a tally adds up`() {
        Tally(1, 2, 3) + Tally(10, 20, 30) shouldBe Tally(11, 22, 33)
        "${RunId.parse("0195d3a0-0000-7000-8000-000000000001")}" shouldBe "0195d3a0-0000-7000-8000-000000000001"
    }
}
