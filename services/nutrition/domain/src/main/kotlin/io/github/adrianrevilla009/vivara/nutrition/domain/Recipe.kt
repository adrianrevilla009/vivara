package io.github.adrianrevilla009.vivara.nutrition.domain

import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.parseUuid
import java.math.RoundingMode
import java.util.UUID

@JvmInline
value class RecipeId(
    val value: UUID,
) {
    override fun toString(): String = value.toString()

    companion object {
        fun parse(text: String) = RecipeId(parseUuid(text))
    }
}

/** A name people read: one line, not empty, at most 200 characters. */
@JvmInline
value class RecipeName private constructor(
    val value: String,
) {
    override fun toString(): String = value

    companion object {
        private const val MOST_CHARACTERS = 200

        fun of(text: String): RecipeName? =
            text
                .trim()
                .takeIf { it.isNotEmpty() && it.length <= MOST_CHARACTERS && it.none(Char::isISOControl) }
                ?.let(::RecipeName)
    }
}

/** Foods that make a number of portions. Like the diary it keeps the nutrients its foods had when it was written. */
data class Recipe(
    val id: RecipeId,
    val name: RecipeName,
    val portions: Quantity,
    val ingredients: List<Content.Food>,
    val author: ActorId,
    /** Whether the whole tenant sees it. */
    val shared: Boolean,
) {
    init {
        require(ingredients.size in 1..MOST_INGREDIENTS) { "A recipe has 1 to $MOST_INGREDIENTS ingredients" }
    }

    /**
     * What one portion holds. A nutrient that some ingredient says nothing about is
     * left out: a sum of the rest would look like a fact.
     */
    val perPortion: Nutrients =
        ingredients.map { it.nutrients }.let { parts ->
            val sum = parts.fold(Nutrients.NONE, Nutrients::plus)
            val known = sum.amounts.filterKeys { key -> parts.all { it[key] != null } }
            Nutrients(known.mapValues { it.value.divide(portions.value, PRECISION, RoundingMode.HALF_UP) }).rounded()
        }

    /** The same dish for another number of people; null when an ingredient would get out of bounds. */
    fun scaledTo(portions: Quantity): Recipe? {
        val scaled =
            ingredients.mapNotNull { food ->
                val amount = food.quantity.value * portions.value
                Quantity
                    .of(amount.divide(this.portions.value, PRECISION, RoundingMode.HALF_UP))
                    ?.let { food.copy(quantity = it) }
            }
        return if (scaled.size == ingredients.size) copy(portions = portions, ingredients = scaled) else null
    }

    companion object {
        const val MOST_INGREDIENTS = 30
        private const val PRECISION = 9
    }
}
