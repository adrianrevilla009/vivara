package io.github.adrianrevilla009.vivara.nutrition.domain

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import java.math.BigDecimal

class TargetTest {
    private fun DailyGoal.summary() =
        listOf(NutrientKey.ENERGY, NutrientKey.PROTEIN, NutrientKey.CARBOHYDRATE, NutrientKey.FAT)
            .joinToString(" ") { "${nutrients[it]?.toPlainString()}" }

    /** Worked out by hand from the published equation. */
    @ParameterizedTest
    @CsvSource(
        // (600 + 1031.25 - 150 - 161) * 1.375 = 1815.3
        "FEMALE, 30, 165, 60, LIGHT, KEEP, 1820 91 228 61",
        // (800 + 1125 - 200 + 5) * 1.55 * 0.85 = 2279.3
        "MALE, 40, 180, 80, MODERATE, LOSE, 2280 114 285 76",
        // (755 + 1093.75 - 125 + 5) * 1.9 * 1.1 = 3613.1
        "MALE, 25, 175, 75.5, VERY_HIGH, GAIN, 3610 181 451 120",
        // (450 + 937.5 - 350 - 161) * 1.2 * 0.85 = 893.9, less than anybody should eat unattended
        "FEMALE, 70, 150, 45, SEDENTARY, LOSE, 1200 60 150 40",
    )
    @Suppress("LongParameterList") // one per measure
    fun `a goal is proposed from the measures of a body`(
        sex: Sex,
        age: Int,
        height: BigDecimal,
        weight: BigDecimal,
        activity: Activity,
        aim: Aim,
        expected: String,
    ) {
        val goal = Body(sex, age, height, weight, activity).propose(aim, Split.BALANCED)

        goal.summary() shouldBe expected
    }

    @Test
    fun `the macros follow the split`() {
        val body = Body(Sex.FEMALE, 30, "165".toBigDecimal(), "60".toBigDecimal(), Activity.LIGHT)

        val goal = body.propose(Aim.KEEP, Split(protein = 40, carbohydrate = 0, fat = 60))

        goal.summary() shouldBe "1820 182 0 121"
        shouldThrow<IllegalArgumentException> { Split(40, 40, 40) }
        shouldThrow<IllegalArgumentException> { Split(-10, 60, 50) }
        // Together these overflow to exactly one hundred.
        shouldThrow<IllegalArgumentException> { Split(Int.MAX_VALUE, Int.MAX_VALUE, 102) }
    }

    @Test
    fun `measures of children or giants are refused`() {
        fun body(
            age: Int = 30,
            height: String = "165",
            weight: String = "60",
        ) = Body(Sex.MALE, age, height.toBigDecimal(), weight.toBigDecimal(), Activity.LIGHT)

        listOf({ body(age = 17) }, { body(height = "99.9") }, { body(weight = "401") })
            .forEach { shouldThrow<IllegalArgumentException> { it() } }
        body(age = 18)
    }

    @Test
    fun `a goal needs energy and every macro`() {
        val all =
            listOf("energyKcal", "proteinG", "carbohydrateG", "fatG").associate {
                NutrientKey(it) to
                    BigDecimal.TEN
            }

        DailyGoal.of(all)?.nutrients shouldBe Nutrients(all)
        DailyGoal.of(all - NutrientKey.FAT) shouldBe null
        DailyGoal.of(all + (NutrientKey("calciumMg") to BigDecimal.ONE)) shouldBe null
        DailyGoal.of(all + (NutrientKey.ENERGY to BigDecimal("20001"))) shouldBe null
    }
}
