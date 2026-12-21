package io.github.adrianrevilla009.vivara.platform.kernel.money

import java.math.BigDecimal
import java.util.Currency

/**
 * An amount of money in the currency's minor unit (cents for EUR), so no
 * floating point ever touches it. Arithmetic across currencies is refused.
 */
data class Money(
    val minorUnits: Long,
    val currency: Currency,
) : Comparable<Money> {
    init {
        require(currency.defaultFractionDigits >= 0) {
            "Currency ${currency.currencyCode} has no fixed minor unit"
        }
    }

    /** The amount in major units with the currency's scale, e.g. 12.50. */
    val amount: BigDecimal get() = BigDecimal.valueOf(minorUnits, currency.defaultFractionDigits)

    operator fun plus(other: Money): Money = Money(Math.addExact(minorUnits, sameCurrency(other)), currency)

    operator fun minus(other: Money): Money = Money(Math.subtractExact(minorUnits, sameCurrency(other)), currency)

    operator fun times(factor: Long): Money = Money(Math.multiplyExact(minorUnits, factor), currency)

    operator fun unaryMinus(): Money = Money(Math.negateExact(minorUnits), currency)

    override fun compareTo(other: Money): Int = minorUnits.compareTo(sameCurrency(other))

    fun isZero(): Boolean = minorUnits == 0L

    fun isNegative(): Boolean = minorUnits < 0

    override fun toString(): String = "${amount.toPlainString()} ${currency.currencyCode}"

    private fun sameCurrency(other: Money): Long {
        require(other.currency == currency) {
            "Cannot combine ${currency.currencyCode} with ${other.currency.currencyCode}"
        }
        return other.minorUnits
    }

    companion object {
        /** Exact conversion from major units; refuses amounts finer than the minor unit. */
        fun of(
            amount: BigDecimal,
            currencyCode: String,
        ): Money {
            val currency = Currency.getInstance(currencyCode)
            require(amount.stripTrailingZeros().scale() <= currency.defaultFractionDigits) {
                "$amount has more decimals than $currencyCode allows"
            }
            return Money(amount.movePointRight(currency.defaultFractionDigits).longValueExact(), currency)
        }

        fun zero(currencyCode: String): Money = Money(0, Currency.getInstance(currencyCode))
    }
}
