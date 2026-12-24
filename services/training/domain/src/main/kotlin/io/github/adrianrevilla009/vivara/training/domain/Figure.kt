package io.github.adrianrevilla009.vivara.training.domain

import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate

/** What is measured once a day. */
enum class FigureKind(
    lowest: String,
    highest: String,
    private val decimals: Int,
) {
    /** Kilograms. */
    WEIGHT("20", "500", 2),

    /** Percent. */
    BODY_FAT("2", "75", 1),

    /** Centimetres, as the ones below. */
    WAIST("30", "300", 1),
    HIPS("30", "300", 1),
    CHEST("30", "300", 1),
    ARM("10", "100", 1),
    THIGH("20", "150", 1),
    STEPS("0", "200000", 0),

    /** Minutes. */
    SLEEP("0", "1440", 0),

    /** Beats a minute. */
    RESTING_HEART_RATE("20", "200", 0),
    ;

    private val range = BigDecimal(lowest)..BigDecimal(highest)

    /** Null when no body has such a figure. Rounded only then: 1e100000000 would become a number of that length. */
    fun value(value: BigDecimal): BigDecimal? = value.takeIf { it in range }?.setScale(decimals, RoundingMode.HALF_UP)
}

/** One value for each day and kind. */
data class Figure(
    val on: LocalDate,
    val kind: FigureKind,
    val value: BigDecimal,
    val source: Source,
)
