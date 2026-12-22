package io.github.adrianrevilla009.vivara.nutrition.application

import io.github.adrianrevilla009.vivara.nutrition.domain.Content
import io.github.adrianrevilla009.vivara.nutrition.domain.Entry
import io.github.adrianrevilla009.vivara.nutrition.domain.FoodId
import io.github.adrianrevilla009.vivara.nutrition.domain.Meal
import io.github.adrianrevilla009.vivara.nutrition.domain.Quantity
import io.github.adrianrevilla009.vivara.nutrition.domain.RecipeId
import io.github.adrianrevilla009.vivara.nutrition.domain.Target
import io.github.adrianrevilla009.vivara.nutrition.domain.Totals
import io.github.adrianrevilla009.vivara.platform.kernel.Outcome
import java.time.LocalDate

enum class Refusal {
    NO_CONSENT,
    NOT_ALLOWED,
    NOT_FOUND,
    FOOD_NOT_FOUND,
    RECIPE_NOT_FOUND,
    NO_SUCH_SERVING,
    WRONG_AMOUNT,
    DAY_FULL,
    LIMIT_REACHED,
    KEY_REUSED,
}

/** How much of a food: in its own measure, or in servings the catalog knows. */
sealed interface Helping {
    data class Measured(
        val quantity: Quantity,
    ) : Helping

    data class Servings(
        val label: String,
        val count: Quantity,
    ) : Helping
}

/** What somebody wants to log. */
sealed interface Intake {
    data class Food(
        val id: FoodId,
        val helping: Helping,
    ) : Intake

    data class Dish(
        val id: RecipeId,
        val portions: Quantity,
    ) : Intake

    data class Quick(
        val content: Content.Quick,
    ) : Intake
}

/** What to change of an entry; the food stays what it is. */
data class Change(
    val meal: Meal,
    val quantity: Quantity? = null,
    val quick: Content.Quick? = null,
)

/** The meals to repeat: all of a day, or one, which may become another. */
data class Copy(
    val from: LocalDate,
    val meal: Meal? = null,
    val asMeal: Meal? = null,
)

data class Day(
    val date: LocalDate,
    val entries: List<Entry>,
    val totals: Totals,
    /** What the person wanted to eat that day. */
    val target: Target?,
    /** False without the consent: the day can be read and entries removed, no more. */
    val canLog: Boolean,
)

/** What the diary or a recipe keeps of a food. */
internal fun Catalog.foodOf(intake: Intake.Food): Outcome<Refusal, Content.Food> =
    find(intake.id)?.helped(intake.helping) ?: Outcome.failure(Refusal.FOOD_NOT_FOUND)

internal fun Recipes.dishOf(intake: Intake.Dish): Outcome<Refusal, Content.Dish> =
    find(intake.id)
        ?.let { Outcome.success(Content.Dish(it.id, "${it.name}", intake.portions, it.perPortion)) }
        ?: Outcome.failure(Refusal.RECIPE_NOT_FOUND)

private fun CatalogFood.helped(helping: Helping): Outcome<Refusal, Content.Food> {
    val serving = (helping as? Helping.Servings)?.let { servings[it.label] }
    val quantity =
        when (helping) {
            is Helping.Measured -> helping.quantity
            is Helping.Servings -> serving?.let { Quantity.of(it.value * helping.count.value) }
        }
    return when {
        quantity != null -> Outcome.success(Content.Food(id, name, brand, quantity, measure, perBase))
        serving == null -> Outcome.failure(Refusal.NO_SUCH_SERVING)
        else -> Outcome.failure(Refusal.WRONG_AMOUNT)
    }
}

/** Null when the change does not fit what was logged. */
internal fun Content.changed(change: Change): Content? =
    when (this) {
        is Content.Food -> if (change.quick == null) copy(quantity = change.quantity ?: quantity) else null
        is Content.Dish -> if (change.quick == null) copy(portions = change.quantity ?: portions) else null
        is Content.Quick -> if (change.quantity == null) change.quick ?: this else null
    }
