package io.github.adrianrevilla009.vivara.dataloader.adapters.outbound

import java.math.BigDecimal
import java.math.RoundingMode

/** More than any food has of anything, so the record is set aside. */
private val TOO_MUCH = BigDecimal("1e12").setScale(0)
private const val MOST_DIGITS = 12
private const val LONGEST_NUMBER = 100

/**
 * The same amount in a form that is safe to calculate with. `1e999999999` is a
 * short text, but any arithmetic on it would write out a billion digits.
 */
internal fun BigDecimal.tamed(): BigDecimal {
    val digitsBeforePoint = precision().toLong() - scale()
    return when {
        signum() == 0 || digitsBeforePoint < -MOST_DIGITS -> BigDecimal.ZERO
        digitsBeforePoint > MOST_DIGITS -> TOO_MUCH
        scale() > MOST_DIGITS -> setScale(MOST_DIGITS, RoundingMode.HALF_UP)
        else -> this
    }
}

/** Null when it is no number. */
internal fun numberIn(text: String): BigDecimal? =
    text.takeIf { it.length <= LONGEST_NUMBER }?.toBigDecimalOrNull()?.tamed()
