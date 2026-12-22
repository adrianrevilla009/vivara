package io.github.adrianrevilla009.vivara.nutrition.domain

import io.github.adrianrevilla009.vivara.platform.kernel.id.parseUuid
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

@JvmInline
value class EntryId(
    val value: UUID,
) {
    override fun toString(): String = value.toString()

    companion object {
        fun parse(text: String) = EntryId(parseUuid(text))
    }
}

/** A food of the catalog. */
@JvmInline
value class FoodId(
    val value: UUID,
) {
    override fun toString(): String = value.toString()

    companion object {
        fun parse(text: String) = FoodId(parseUuid(text))
    }
}

enum class Meal { BREAKFAST, LUNCH, DINNER, SNACK }

/** What an amount is measured in; the nutrients of a food are given for [base] of it. */
enum class Measure(
    val base: BigDecimal,
) {
    G(100.toBigDecimal()),
    ML(100.toBigDecimal()),
}

/** How much somebody ate, with three decimals at most. */
@JvmInline
value class Quantity private constructor(
    val value: BigDecimal,
) {
    override fun toString(): String = value.toPlainString()

    companion object {
        private val MOST = 10_000.toBigDecimal()

        /** Null when nobody can eat that. */
        fun of(amount: BigDecimal): Quantity? =
            amount
                .takeIf { it.isReadable && it <= MOST }
                ?.rounded()
                ?.takeIf { it.signum() > 0 }
                ?.let(::Quantity)
    }
}

/** What an entry of the diary holds. */
sealed interface Content {
    /** Exact, not rounded. */
    val nutrients: Nutrients

    /**
     * A food as it was when it was logged. The copy keeps the diary true: a later
     * correction in the catalog does not rewrite what somebody saw that day.
     */
    data class Food(
        val id: FoodId,
        val name: String,
        val brand: String?,
        val quantity: Quantity,
        val measure: Measure,
        /** In the base amount of [measure]. */
        val perBase: Nutrients,
    ) : Content {
        override val nutrients = perBase * quantity.value.divide(measure.base)
    }

    /** Portions of a recipe, copied like a food. */
    data class Dish(
        val id: RecipeId,
        val name: String,
        val portions: Quantity,
        val perPortion: Nutrients,
    ) : Content {
        override val nutrients = perPortion * portions.value
    }

    /** Calories and macros typed in by hand. */
    @ConsistentCopyVisibility
    data class Quick private constructor(
        val name: String?,
        override val nutrients: Nutrients,
    ) : Content {
        companion object {
            private const val MOST_CHARACTERS = 200
            private val MOST_GRAMS = 5_000.toBigDecimal()
            private val MOST =
                mapOf(
                    NutrientKey.ENERGY to 20_000.toBigDecimal(),
                    NutrientKey.PROTEIN to MOST_GRAMS,
                    NutrientKey.CARBOHYDRATE to MOST_GRAMS,
                    NutrientKey.FAT to MOST_GRAMS,
                )

            /** Null unless there is energy, and nothing but sensible macros besides. */
            fun of(
                name: String?,
                amounts: Map<NutrientKey, BigDecimal>,
            ): Quick? {
                val text = name?.trim()?.ifEmpty { null }
                val sensible = NutrientKey.ENERGY in amounts && amounts.all { (key, amount) -> isSensible(key, amount) }
                val readable = text == null || (text.length <= MOST_CHARACTERS && text.none(Char::isISOControl))
                return if (sensible && readable) Quick(text, Nutrients(amounts).rounded()) else null
            }

            private fun isSensible(
                key: NutrientKey,
                amount: BigDecimal,
            ): Boolean {
                val most = MOST[key]
                return most != null && amount.isReadable && amount.signum() >= 0 && amount <= most
            }
        }
    }
}

data class Entry(
    val id: EntryId,
    /** The day it counts for, as the person sees it; no change of time zone moves it. */
    val date: LocalDate,
    val meal: Meal,
    val content: Content,
    val loggedAt: Instant,
)

/** The sums of one day. */
data class Totals(
    val nutrients: Nutrients,
    /** Nutrients that some entries say nothing about: the real sum may be higher. */
    val incomplete: Set<NutrientKey>,
) {
    companion object {
        fun of(entries: List<Entry>): Totals {
            val parts = entries.map { it.content.nutrients }
            val sum = parts.fold(Nutrients.NONE, Nutrients::plus)
            val incomplete = sum.amounts.keys.filter { key -> parts.any { it[key] == null } }
            return Totals(sum.rounded(), incomplete.toSortedSet())
        }
    }
}
