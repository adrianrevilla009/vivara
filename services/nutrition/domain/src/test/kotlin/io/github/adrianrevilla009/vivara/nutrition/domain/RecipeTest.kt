package io.github.adrianrevilla009.vivara.nutrition.domain

import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.UuidV7
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.math.BigDecimal

class RecipeTest {
    private fun quantity(amount: String) = Quantity.of(BigDecimal(amount))!!

    private fun food(
        grams: String,
        vararg per100: Pair<String, String>,
    ) = Content.Food(
        FoodId(UuidV7.generate()),
        "Food",
        null,
        quantity(grams),
        Measure.G,
        Nutrients(per100.associate { (key, amount) -> NutrientKey(key) to BigDecimal(amount) }),
    )

    private fun recipe(
        portions: String,
        vararg foods: Content.Food,
    ) = Recipe(
        RecipeId(UuidV7.generate()),
        RecipeName.of("Lentils")!!,
        quantity(portions),
        foods.toList(),
        ActorId.new(),
        shared = false,
    )

    private val lentils = food("300", "energyKcal" to "350", "proteinG" to "24", "ironMg" to "7.5")
    private val oil = food("20", "energyKcal" to "884", "proteinG" to "0")

    @Test
    fun `a portion has its share of everything every ingredient knows`() {
        // Energy (1050 + 176.8) / 3; nothing is known about the iron of the oil, so none is claimed.
        recipe("3", lentils, oil).perPortion.amounts shouldBe
            mapOf(NutrientKey.ENERGY to BigDecimal("408.933"), NutrientKey.PROTEIN to BigDecimal("24"))
        recipe("1.5", lentils).perPortion[NutrientKey("ironMg")] shouldBe BigDecimal("15")
    }

    @Test
    fun `scaling changes the amounts and not the portion`() {
        val dish = recipe("3", lentils, oil)
        val party = dish.scaledTo(quantity("12"))!!

        party.ingredients.map { "${it.quantity}" } shouldBe listOf("1200", "80")
        party.perPortion shouldBe dish.perPortion
        dish.scaledTo(quantity("2"))?.ingredients?.map { "${it.quantity}" } shouldBe listOf("200", "13.333")
        dish.scaledTo(quantity("1000")) shouldBe null
    }

    @Test
    fun `eaten portions multiply`() {
        val dish = recipe("3", lentils, oil)

        Content.Dish(dish.id, "Lentils", quantity("1.5"), dish.perPortion).nutrients[NutrientKey.ENERGY] shouldBe
            BigDecimal("613.3995")
    }

    @Test
    fun `a recipe has a name and ingredients`() {
        listOf(" ", "a\nb", "x".repeat(201)).map { RecipeName.of(it) } shouldBe listOf(null, null, null)
        "${RecipeName.of(" Lentils ")}" shouldBe "Lentils"
        shouldThrow<IllegalArgumentException> { recipe("1") }
        shouldThrow<IllegalArgumentException> { recipe("1", *Array(31) { oil }) }
        val id = "0195d3a0-0000-7000-8000-000000000001"
        "${RecipeId.parse(id)}" shouldBe id
    }
}
