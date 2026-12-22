package io.github.adrianrevilla009.vivara.nutrition.adapters.inbound

import io.github.adrianrevilla009.vivara.nutrition.application.Change
import io.github.adrianrevilla009.vivara.nutrition.application.Copy
import io.github.adrianrevilla009.vivara.nutrition.application.Day
import io.github.adrianrevilla009.vivara.nutrition.application.Helping
import io.github.adrianrevilla009.vivara.nutrition.application.Intake
import io.github.adrianrevilla009.vivara.nutrition.domain.Content
import io.github.adrianrevilla009.vivara.nutrition.domain.Entry
import io.github.adrianrevilla009.vivara.nutrition.domain.FoodId
import io.github.adrianrevilla009.vivara.nutrition.domain.NutrientKey
import io.github.adrianrevilla009.vivara.nutrition.domain.Nutrients
import io.github.adrianrevilla009.vivara.nutrition.domain.Quantity
import io.github.adrianrevilla009.vivara.nutrition.domain.RecipeId
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

data class ServingsMessage(
    val label: String?,
    val count: BigDecimal?,
)

data class FoodIntakeMessage(
    val id: String?,
    val amount: BigDecimal?,
    val servings: ServingsMessage?,
)

data class QuickMessage(
    val name: String?,
    val energyKcal: BigDecimal?,
    val proteinG: BigDecimal?,
    val carbohydrateG: BigDecimal?,
    val fatG: BigDecimal?,
)

data class DishMessage(
    val id: String?,
    val portions: BigDecimal?,
)

data class LogRequest(
    val meal: String?,
    val food: FoodIntakeMessage?,
    val recipe: DishMessage?,
    val quick: QuickMessage?,
)

data class ChangeRequest(
    val meal: String?,
    val amount: BigDecimal?,
    val quick: QuickMessage?,
)

data class CopyRequest(
    val from: String?,
    val meal: String?,
    val asMeal: String?,
)

data class LoggedResponse(
    val id: UUID,
)

data class CopiedResponse(
    val entries: Int,
)

data class EntryResponse(
    val id: UUID,
    val meal: String,
    /** FOOD, RECIPE or QUICK. */
    val kind: String,
    val name: String?,
    val brand: String?,
    val foodId: UUID?,
    val recipeId: UUID?,
    val amount: BigDecimal?,
    val measure: String?,
    val nutrients: Map<String, BigDecimal>,
    val loggedAt: Instant,
)

data class TargetResponse(
    val from: LocalDate,
    val goal: GoalMessage,
)

data class DayResponse(
    val date: LocalDate,
    val canLog: Boolean,
    val target: TargetResponse?,
    val entries: List<EntryResponse>,
    val totals: Map<String, BigDecimal>,
    val incomplete: List<String>,
)

internal fun Day.toResponse() =
    DayResponse(
        date = date,
        canLog = canLog,
        target = target?.let { TargetResponse(it.from, it.goal.toMessage()) },
        entries = entries.map { it.toResponse() },
        totals = totals.nutrients.toMessage(),
        incomplete = totals.incomplete.map { it.value },
    )

private fun Entry.toResponse(): EntryResponse {
    val food = content as? Content.Food
    val dish = content as? Content.Dish
    return EntryResponse(
        id = id.value,
        meal = meal.name,
        kind =
            when (content) {
                is Content.Food -> "FOOD"
                is Content.Dish -> "RECIPE"
                is Content.Quick -> "QUICK"
            },
        name = food?.name ?: dish?.name ?: (content as? Content.Quick)?.name,
        brand = food?.brand,
        foodId = food?.id?.value,
        recipeId = dish?.id?.value,
        amount = (food?.quantity ?: dish?.portions)?.value,
        measure = food?.measure?.name,
        nutrients = content.nutrients.rounded().toMessage(),
        loggedAt = loggedAt,
    )
}

internal fun Nutrients.toMessage() = amounts.mapKeys { it.key.value }

internal fun LogRequest.toIntake(): Intake =
    listOfNotNull(food?.toIntake("/food"), recipe?.toIntake(), quick?.toContent()?.let(Intake::Quick))
        .singleOrNull()
        .orWrong("", "needs exactly one of 'food', 'recipe' and 'quick'")

private fun DishMessage.toIntake() =
    Intake.Dish(
        id?.let { runCatching { RecipeId.parse(it) }.getOrNull() }.orWrong("/recipe/id"),
        portions?.let(Quantity::of).orWrong("/recipe/portions"),
    )

internal fun FoodIntakeMessage.toIntake(pointer: String): Intake.Food {
    val food = id?.let { runCatching { FoodId.parse(it) }.getOrNull() }.orWrong("$pointer/id")
    val helping =
        when {
            amount != null && servings == null -> {
                Helping.Measured(Quantity.of(amount).orWrong("$pointer/amount"))
            }

            servings != null && amount == null -> {
                val count = servings.count?.let(Quantity::of).orWrong("$pointer/servings/count")
                Helping.Servings(servings.label.orWrong("$pointer/servings/label"), count)
            }

            else -> {
                throw violation(pointer, "needs either 'amount' or 'servings'")
            }
        }
    return Intake.Food(food, helping)
}

private fun QuickMessage.toContent(): Content.Quick {
    val amounts =
        mapOf(
            NutrientKey.ENERGY to energyKcal,
            NutrientKey.PROTEIN to proteinG,
            NutrientKey.CARBOHYDRATE to carbohydrateG,
            NutrientKey.FAT to fatG,
        )
    val known = amounts.mapNotNull { (key, amount) -> amount?.let { key to it } }.toMap()
    return Content.Quick.of(name, known).orWrong("/quick", "needs energyKcal, and no more than a day of eating")
}

internal fun ChangeRequest.toChange() =
    Change(
        meal = meal(meal, "/meal").orWrong("/meal"),
        quantity = amount?.let { Quantity.of(it).orWrong("/amount") },
        quick = quick?.toContent(),
    )

internal fun CopyRequest.toCopy() =
    Copy(
        from = from?.let(::diaryDate).orWrong("/from"),
        meal = meal(meal, "/meal"),
        asMeal = meal(asMeal, "/asMeal").also { if (it != null) meal.orWrong("/meal", "is needed with 'asMeal'") },
    )
