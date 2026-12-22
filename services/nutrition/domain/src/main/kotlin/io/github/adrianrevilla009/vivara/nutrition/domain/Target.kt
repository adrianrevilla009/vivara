package io.github.adrianrevilla009.vivara.nutrition.domain

import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate

/** Energy and macros somebody wants to eat each day. */
@JvmInline
value class DailyGoal private constructor(
    val nutrients: Nutrients,
) {
    companion object {
        /** Null unless energy and the three macros are there and make sense. */
        fun of(amounts: Map<NutrientKey, BigDecimal>): DailyGoal? =
            Content.Quick
                .of(null, amounts)
                ?.takeIf { it.nutrients.amounts.keys == KEYS }
                ?.let { DailyGoal(it.nutrients) }

        private val KEYS = setOf(NutrientKey.ENERGY, NutrientKey.PROTEIN, NutrientKey.CARBOHYDRATE, NutrientKey.FAT)
    }
}

/** A goal that holds from a day on, until the next one. */
data class Target(
    val from: LocalDate,
    val goal: DailyGoal,
)

enum class Sex(
    /** The constant of the Mifflin-St Jeor equation. */
    val constant: Int,
) {
    FEMALE(-161),
    MALE(5),
}

/** How much more than at rest somebody spends. */
enum class Activity(
    val factor: BigDecimal,
) {
    SEDENTARY("1.2".toBigDecimal()),
    LIGHT("1.375".toBigDecimal()),
    MODERATE("1.55".toBigDecimal()),
    HIGH("1.725".toBigDecimal()),
    VERY_HIGH("1.9".toBigDecimal()),
}

enum class Aim(
    val factor: BigDecimal,
) {
    LOSE("0.85".toBigDecimal()),
    KEEP(BigDecimal.ONE),
    GAIN("1.1".toBigDecimal()),
}

/** Percent of the energy that comes from each macro; together one hundred. */
data class Split(
    val protein: Int,
    val carbohydrate: Int,
    val fat: Int,
) {
    init {
        require(listOf(protein, carbohydrate, fat).all { it in 0..WHOLE }) { "A share is 0 to $WHOLE" }
        require(protein + carbohydrate + fat == WHOLE) { "The shares must add up to $WHOLE" }
    }

    companion object {
        const val WHOLE = 100

        /** Within the ranges of the European Food Safety Authority: 45 to 60 of carbohydrate, 20 to 35 of fat. */
        val BALANCED = Split(protein = 20, carbohydrate = 50, fat = 30)
    }
}

/** Measures of an adult; they are used once and never stored. */
data class Body(
    val sex: Sex,
    val age: Int,
    val heightCm: BigDecimal,
    val weightKg: BigDecimal,
    val activity: Activity,
) {
    init {
        require(age in ADULTS) { "The equation holds for adults only" }
        require(heightCm in HEIGHTS && weightKg in WEIGHTS) { "Nobody is that tall or heavy" }
    }

    /** Energy at rest by Mifflin and St Jeor (1990): 10 kg + 6.25 cm - 5 years + constant. */
    private val atRest: BigDecimal
        get() = weightKg * PER_KG + heightCm * PER_CM - (age * PER_YEAR).toBigDecimal() + sex.constant.toBigDecimal()

    /** A starting point, not medical advice. Never below [LEAST], whatever the aim: that needs a professional. */
    fun propose(
        aim: Aim,
        split: Split,
    ): DailyGoal {
        val energy = (atRest * activity.factor * aim.factor).max(LEAST).toNearest(TENS)

        fun grams(
            share: Int,
            kcalPerGram: Int,
        ) = (energy * share.toBigDecimal()).divide((Split.WHOLE * kcalPerGram).toBigDecimal(), 0, RoundingMode.HALF_UP)

        val amounts =
            mapOf(
                NutrientKey.ENERGY to energy,
                NutrientKey.PROTEIN to grams(split.protein, KCAL_PER_GRAM),
                NutrientKey.CARBOHYDRATE to grams(split.carbohydrate, KCAL_PER_GRAM),
                NutrientKey.FAT to grams(split.fat, KCAL_PER_GRAM_OF_FAT),
            )
        return checkNotNull(DailyGoal.of(amounts)) { "The measures allowed give a goal that is not" }
    }

    private fun BigDecimal.toNearest(step: BigDecimal) = divide(step, 0, RoundingMode.HALF_UP) * step

    companion object {
        val ADULTS = 18..110
        val HEIGHTS = 100.toBigDecimal()..250.toBigDecimal()
        val WEIGHTS = 30.toBigDecimal()..400.toBigDecimal()
        val LEAST = 1200.toBigDecimal()
        private val PER_KG = BigDecimal.TEN
        private val PER_CM = "6.25".toBigDecimal()
        private const val PER_YEAR = 5
        private val TENS = BigDecimal.TEN
        private const val KCAL_PER_GRAM = 4
        private const val KCAL_PER_GRAM_OF_FAT = 9
    }
}
