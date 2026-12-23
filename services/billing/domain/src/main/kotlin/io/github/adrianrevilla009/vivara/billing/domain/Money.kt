package io.github.adrianrevilla009.vivara.billing.domain

/** An amount in euro cents. One currency for now; a second one means a second field, not a second meaning. */
@JvmInline
value class Money(
    val cents: Long,
) : Comparable<Money> {
    init {
        require(cents >= 0) { "An amount is not negative" }
    }

    override fun compareTo(other: Money) = cents.compareTo(other.cents)

    /** A share of it, rounded to the nearest cent. */
    fun percent(percent: Int): Money = Money((cents * percent + HALF) / HUNDRED)

    companion object {
        const val CURRENCY = "eur"
        val FREE = Money(0)
        private const val HUNDRED = 100
        private const val HALF = 50
    }
}
