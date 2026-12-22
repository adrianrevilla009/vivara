package io.github.adrianrevilla009.vivara.queryservice.domain

import java.math.BigDecimal
import java.math.RoundingMode

/** A key of the food catalog's API, such as `energyKcal`. */
@JvmInline
value class NutrientKey(
    val value: String,
) {
    init {
        require(value.matches(SHAPE)) { "A nutrient key is a word" }
    }

    override fun toString(): String = value

    private companion object {
        val SHAPE = Regex("[a-zA-Z0-9]{1,40}")
    }
}

@JvmInline
value class Nutrients(
    val amounts: Map<NutrientKey, BigDecimal>,
) {
    init {
        // The scale is checked first: sums of numbers with a huge exponent exhaust the memory.
        require(amounts.values.all { it.scale() in -MOST_DIGITS..MOST_DIGITS && it.precision() <= MOST_DIGITS }) {
            "An amount is out of bounds"
        }
        require(amounts.values.all { it.signum() >= 0 }) { "An amount cannot be negative" }
    }

    companion object {
        private const val MOST_DIGITS = 20
        private const val DECIMALS = 3

        /** Per nutrient, over the parts that know it: a day that says nothing about iron is not a day without iron. */
        fun averageOf(parts: List<Nutrients>): Nutrients =
            Nutrients(
                parts.flatMap { it.amounts.entries }.groupBy({ it.key }, { it.value }).mapValues { (_, amounts) ->
                    amounts
                        .reduce(BigDecimal::add)
                        .divide(amounts.size.toBigDecimal(), DECIMALS, RoundingMode.HALF_UP)
                },
            )
    }
}
