package io.github.adrianrevilla009.vivara.nutrition.domain

import java.math.BigDecimal
import java.math.RoundingMode

private const val DECIMALS = 3
private const val MOST_DIGITS = 30

/** Names a nutrient as the food catalog does; it ends with its unit, such as `calciumMg`. */
@JvmInline
value class NutrientKey(
    val value: String,
) : Comparable<NutrientKey> {
    init {
        require(PATTERN.matches(value)) { "'$value' names no nutrient" }
    }

    override fun compareTo(other: NutrientKey) = value.compareTo(other.value)

    override fun toString(): String = value

    companion object {
        private val PATTERN = Regex("^[a-zA-Z0-9]{1,30}(Kcal|G|Mg|Ug)$")
        val ENERGY = NutrientKey("energyKcal")
        val PROTEIN = NutrientKey("proteinG")
        val CARBOHYDRATE = NutrientKey("carbohydrateG")
        val FAT = NutrientKey("fatG")
    }
}

/** Amounts of nutrients. One that nobody measured is absent, which is not the same as zero. */
data class Nutrients(
    val amounts: Map<NutrientKey, BigDecimal>,
) {
    init {
        require(amounts.values.all { it.isReadable && it.signum() >= 0 }) { "An amount is negative or not readable" }
    }

    operator fun get(key: NutrientKey): BigDecimal? = amounts[key]

    operator fun times(factor: BigDecimal) = Nutrients(amounts.mapValues { it.value * factor })

    operator fun plus(other: Nutrients) =
        Nutrients(
            (amounts.keys + other.amounts.keys).associateWith {
                (amounts[it] ?: BigDecimal.ZERO) + (other.amounts[it] ?: BigDecimal.ZERO)
            },
        )

    /** For people and other services; sums are made of exact amounts and rounded once. */
    fun rounded() = Nutrients(amounts.mapValues { it.value.rounded() }.toSortedMap())

    companion object {
        val NONE = Nutrients(emptyMap())
    }
}

/** Whether it is safe to calculate with: `1e-999999999` is a short text, but fills the memory when written out. */
internal val BigDecimal.isReadable get() = scale() in -MOST_DIGITS..MOST_DIGITS

/** Three decimals at most, in one spelling: 1.50 and 1.5 are both 1.5. */
internal fun BigDecimal.rounded(): BigDecimal {
    val plain = setScale(DECIMALS, RoundingMode.HALF_UP).stripTrailingZeros()
    return if (plain.scale() < 0) plain.setScale(0) else plain
}
