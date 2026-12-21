package io.github.adrianrevilla009.vivara.platform.kernel.money

import java.math.BigDecimal

/** A unit of measure. Products define their own units; the kernel stays generic. */
interface MeasurementUnit {
    val symbol: String
}

/** A decimal amount of one unit. Arithmetic across different units is refused. */
data class Quantity<U : MeasurementUnit>(
    val amount: BigDecimal,
    val unit: U,
) : Comparable<Quantity<U>> {
    operator fun plus(other: Quantity<U>): Quantity<U> = Quantity(amount + sameUnit(other), unit)

    operator fun minus(other: Quantity<U>): Quantity<U> = Quantity(amount - sameUnit(other), unit)

    operator fun times(factor: BigDecimal): Quantity<U> = Quantity(amount * factor, unit)

    override fun compareTo(other: Quantity<U>): Int = amount.compareTo(sameUnit(other))

    /** Equal amounts are equal whatever their scale: 3 m == 3.00 m. */
    override fun equals(other: Any?): Boolean =
        other is Quantity<*> && other.unit == unit && other.amount.compareTo(amount) == 0

    override fun hashCode(): Int = 31 * amount.stripTrailingZeros().hashCode() + unit.hashCode()

    override fun toString(): String = "${amount.toPlainString()} ${unit.symbol}"

    private fun sameUnit(other: Quantity<U>): BigDecimal {
        require(other.unit == unit) { "Cannot combine ${unit.symbol} with ${other.unit.symbol}" }
        return other.amount
    }
}
