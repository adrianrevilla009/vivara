package io.github.adrianrevilla009.vivara.foodcatalog.domain

import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.kernel.id.parseUuid
import java.math.BigDecimal
import java.util.UUID

@JvmInline
value class FoodId(
    val value: UUID,
) {
    override fun toString(): String = value.toString()

    companion object {
        fun parse(text: String): FoodId = FoodId(parseUuid(text))
    }
}

/** A short text for people: one line, 1 to [MAX_LENGTH] code points, single spaces. */
@JvmInline
value class Label private constructor(
    val value: String,
) {
    override fun toString(): String = value

    companion object {
        const val MAX_LENGTH = 200
        private val SPACES = Regex("\\s+")

        /** Null when nothing readable is left or it is too long. */
        fun of(text: String): Label? {
            val label = text.replace(SPACES, " ").trim()
            val fits = label.isNotEmpty() && label.codePointCount(0, label.length) <= MAX_LENGTH
            return if (fits && label.none(Char::isISOControl)) Label(label) else null
        }
    }
}

/**
 * A trade item number. EAN-8, UPC-A, EAN-13 and GTIN-14 are one number with a
 * different count of leading zeros, so all are kept with 14 digits.
 */
@JvmInline
value class Barcode private constructor(
    val value: String,
) {
    override fun toString(): String = value

    companion object {
        const val LENGTH = 14
        private val DIGITS = Regex("^[0-9]{8,14}$")
        private const val ODD_WEIGHT = 3
        private const val BASE = 10

        /** Null when [text] is no number of that kind or its check digit is wrong. */
        fun of(text: String): Barcode? {
            if (!DIGITS.matches(text)) return null
            val code = text.padStart(LENGTH, '0')
            val sum =
                code
                    .mapIndexed { index, digit ->
                        digit.digitToInt() * (
                            if (index % 2 ==
                                0
                            ) {
                                ODD_WEIGHT
                            } else {
                                1
                            }
                        )
                    }.sum()
            return if (sum % BASE == 0 && code.any { it != '0' }) Barcode(code) else null
        }
    }
}

/** What the nutrients are measured against: 100 grams or 100 millilitres. */
enum class Basis { G, ML }

/** A usual portion, for example a slice of 30 g; [amount] is in the unit of the food's [Basis]. */
@ConsistentCopyVisibility
data class Serving private constructor(
    val label: Label,
    val amount: BigDecimal,
) {
    companion object {
        val MAX: BigDecimal = 5_000.toBigDecimal()

        /** How many a food may have. */
        const val LIMIT = 10

        /** Null when the amount, rounded to three decimals, is not above 0 and at most [MAX]. */
        fun of(
            label: Label,
            amount: BigDecimal,
        ): Serving? =
            amount
                .takeIf { it.isReadable && it <= MAX }
                ?.rounded()
                ?.takeIf { it.signum() > 0 }
                ?.let { Serving(label, it) }
    }
}

/** What a food is, wherever it comes from. */
data class FoodFacts(
    val name: Label,
    /** The name in another language, if the source has one. */
    val otherName: Label? = null,
    val brand: Label? = null,
    val barcode: Barcode? = null,
    val basis: Basis = Basis.G,
    val nutrition: Nutrition,
    val servings: List<Serving> = emptyList(),
) {
    init {
        require(servings.size <= Serving.LIMIT) { "A food has at most ${Serving.LIMIT} servings" }
    }
}

/** Where global foods come from, and what their owners ask for. */
enum class Source(
    val licence: String,
) {
    USDA("CC0-1.0"),
    OPEN_FOOD_FACTS("ODbL-1.0"),
    BEDCA("LicenseRef-BEDCA"),
    AESAN("LicenseRef-AESAN"),
}

sealed interface Origin {
    /** Loaded from outside, for everybody. */
    data class Global(
        val source: Source,
        val sourceId: String,
    ) : Origin

    /** Added by [author], for themselves or, when [shared], for the whole tenant. */
    data class Own(
        val tenant: TenantId,
        val author: ActorId,
        val shared: Boolean,
    ) : Origin
}

data class Food(
    val id: FoodId,
    val facts: FoodFacts,
    val origin: Origin,
)
