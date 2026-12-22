package io.github.adrianrevilla009.vivara.foodcatalog.domain

import io.github.adrianrevilla009.vivara.platform.kernel.Outcome
import java.math.BigDecimal
import java.math.RoundingMode

/** Pure fat has 900 kcal; labels round up. */
private const val MAX_KCAL = 950
private const val MAX_GRAMS = 100
private const val MAX_MILLIGRAMS = 100_000
private const val MAX_MICROGRAMS = 1_000_000

/** What is measured. [key] names it in contracts and ends with its unit. */
enum class Nutrient(
    val key: String,
) {
    ENERGY("energyKcal"),
    PROTEIN("proteinG"),

    /** Without fibre, as European labels do. */
    CARBOHYDRATE("carbohydrateG"),
    SUGAR("sugarG"),
    FAT("fatG"),
    SATURATED_FAT("saturatedFatG"),
    FIBER("fiberG"),
    SALT("saltG"),
    CALCIUM("calciumMg"),
    IRON("ironMg"),
    MAGNESIUM("magnesiumMg"),
    PHOSPHORUS("phosphorusMg"),
    POTASSIUM("potassiumMg"),
    ZINC("zincMg"),
    VITAMIN_C("vitaminCMg"),
    VITAMIN_E("vitaminEMg"),
    THIAMIN("thiaminMg"),
    RIBOFLAVIN("riboflavinMg"),
    NIACIN("niacinMg"),
    VITAMIN_B6("vitaminB6Mg"),
    IODINE("iodineUg"),
    SELENIUM("seleniumUg"),
    VITAMIN_A("vitaminAUg"),
    VITAMIN_B12("vitaminB12Ug"),
    VITAMIN_D("vitaminDUg"),
    FOLATE("folateUg"),
    ;

    /** The largest amount 100 g can hold; of vitamins and trace elements, more than any food or supplement has. */
    val max: BigDecimal =
        when {
            key.endsWith("Kcal") -> MAX_KCAL
            key.endsWith("Ug") -> MAX_MICROGRAMS
            key.endsWith("Mg") -> MAX_MILLIGRAMS
            else -> MAX_GRAMS
        }.toBigDecimal()

    companion object {
        private val byKey = entries.associateBy { it.key }

        fun ofKey(key: String): Nutrient? = byKey[key]
    }
}

enum class InvalidNutrition { UNREADABLE, NEGATIVE, TOO_HIGH, NO_ENERGY, PART_ABOVE_WHOLE, MORE_THAN_THE_WHOLE }

private const val DECIMALS = 3
private const val MOST_DIGITS = 30

/**
 * Whether it is safe to calculate with: `1e-999999999` is a short text, but written
 * out it fills the memory.
 */
internal val BigDecimal.isReadable get() = scale() in -MOST_DIGITS..MOST_DIGITS && precision() <= MOST_DIGITS

/** One spelling per amount, so equal foods compare equal: 1.50 and 1.5 are both 1.5. */
internal fun BigDecimal.rounded(): BigDecimal {
    val plain = setScale(DECIMALS, RoundingMode.HALF_UP).stripTrailingZeros()
    return if (plain.scale() < 0) plain.setScale(0) else plain
}

/** Nutrients in 100 g or 100 ml. A nutrient nobody measured is absent, which is not the same as zero. */
@JvmInline
value class Nutrition private constructor(
    val amounts: Map<Nutrient, BigDecimal>,
) {
    operator fun get(nutrient: Nutrient): BigDecimal? = amounts[nutrient]

    companion object {
        /** Labels round every amount on its own, so sums and parts may pass the whole a little. */
        private val WHOLE = 105.toBigDecimal()
        private val ROUNDING = BigDecimal.ONE
        private val COMPONENTS =
            listOf(Nutrient.PROTEIN, Nutrient.CARBOHYDRATE, Nutrient.FAT, Nutrient.FIBER, Nutrient.SALT)
        private val PARTS =
            mapOf(Nutrient.SUGAR to Nutrient.CARBOHYDRATE, Nutrient.SATURATED_FAT to Nutrient.FAT)

        fun per100(amounts: Map<Nutrient, BigDecimal>): Outcome<InvalidNutrition, Nutrition> =
            when {
                amounts.values.any { !it.isReadable } -> {
                    Outcome.failure(InvalidNutrition.UNREADABLE)
                }

                amounts.values.any { it.signum() < 0 } -> {
                    Outcome.failure(InvalidNutrition.NEGATIVE)
                }

                amounts.any { (nutrient, amount) -> amount > nutrient.max } -> {
                    Outcome.failure(InvalidNutrition.TOO_HIGH)
                }

                Nutrient.ENERGY !in amounts -> {
                    Outcome.failure(InvalidNutrition.NO_ENERGY)
                }

                PARTS.any { (part, whole) -> amounts.exceeds(part, whole) } -> {
                    Outcome.failure(InvalidNutrition.PART_ABOVE_WHOLE)
                }

                COMPONENTS.sumOf { amounts[it] ?: BigDecimal.ZERO } > WHOLE -> {
                    Outcome.failure(InvalidNutrition.MORE_THAN_THE_WHOLE)
                }

                else -> {
                    Outcome.success(Nutrition(amounts.mapValues { it.value.rounded() }.toSortedMap()))
                }
            }

        /** False when either is unknown. */
        private fun Map<Nutrient, BigDecimal>.exceeds(
            part: Nutrient,
            whole: Nutrient,
        ): Boolean {
            val most = this[whole]?.plus(ROUNDING)
            return most != null && (this[part] ?: BigDecimal.ZERO) > most
        }
    }
}
