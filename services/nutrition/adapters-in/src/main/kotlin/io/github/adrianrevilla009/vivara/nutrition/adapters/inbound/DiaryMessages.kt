package io.github.adrianrevilla009.vivara.nutrition.adapters.inbound

import io.github.adrianrevilla009.vivara.nutrition.application.Change
import io.github.adrianrevilla009.vivara.nutrition.application.Copy
import io.github.adrianrevilla009.vivara.nutrition.application.Day
import io.github.adrianrevilla009.vivara.nutrition.application.Helping
import io.github.adrianrevilla009.vivara.nutrition.application.Intake
import io.github.adrianrevilla009.vivara.nutrition.domain.Content
import io.github.adrianrevilla009.vivara.nutrition.domain.Entry
import io.github.adrianrevilla009.vivara.nutrition.domain.FoodId
import io.github.adrianrevilla009.vivara.nutrition.domain.Meal
import io.github.adrianrevilla009.vivara.nutrition.domain.NutrientKey
import io.github.adrianrevilla009.vivara.nutrition.domain.Nutrients
import io.github.adrianrevilla009.vivara.nutrition.domain.Quantity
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

data class LogRequest(
    val meal: String?,
    val food: FoodIntakeMessage?,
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
    /** FOOD or QUICK. */
    val kind: String,
    val name: String?,
    val brand: String?,
    val foodId: UUID?,
    val amount: BigDecimal?,
    val measure: String?,
    val nutrients: Map<String, BigDecimal>,
    val loggedAt: Instant,
)

data class DayResponse(
    val date: LocalDate,
    val canLog: Boolean,
    val entries: List<EntryResponse>,
    val totals: Map<String, BigDecimal>,
    val incomplete: List<String>,
)

internal fun Day.toResponse() =
    DayResponse(
        date = date,
        canLog = canLog,
        entries = entries.map { it.toResponse() },
        totals = totals.nutrients.toMessage(),
        incomplete = totals.incomplete.map { it.value },
    )

private fun Entry.toResponse(): EntryResponse {
    val food = content as? Content.Food
    return EntryResponse(
        id = id.value,
        meal = meal.name,
        kind = if (food == null) "QUICK" else "FOOD",
        name = food?.name ?: (content as? Content.Quick)?.name,
        brand = food?.brand,
        foodId = food?.id?.value,
        amount = food?.quantity?.value,
        measure = food?.measure?.name,
        nutrients = content.nutrients.rounded().toMessage(),
        loggedAt = loggedAt,
    )
}

private fun Nutrients.toMessage() = amounts.mapKeys { it.key.value }

internal fun LogRequest.toIntake(): Intake =
    when {
        food != null && quick == null -> food.toIntake()
        quick != null && food == null -> Intake.Quick(quick.toContent())
        else -> throw violation("", "needs either 'food' or 'quick'")
    }

private fun FoodIntakeMessage.toIntake(): Intake {
    val food = id?.let { runCatching { FoodId.parse(it) }.getOrNull() }.orWrong("/food/id")
    val helping =
        when {
            amount != null && servings == null -> {
                Helping.Measured(Quantity.of(amount).orWrong("/food/amount"))
            }

            servings != null && amount == null -> {
                val count = servings.count?.let(Quantity::of).orWrong("/food/servings/count")
                Helping.Servings(servings.label.orWrong("/food/servings/label"), count)
            }

            else -> {
                throw violation("/food", "needs either 'amount' or 'servings'")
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

/** Null when it is not given. */
internal fun meal(
    text: String?,
    pointer: String,
): Meal? = text?.let { Meal.entries.find { meal -> meal.name == it }.orWrong(pointer) }

private const val FIRST_YEAR = 2000
private const val LAST_YEAR = 2199

/** Null when it is no date of a diary. */
internal fun diaryDate(text: String): LocalDate? =
    runCatching { LocalDate.parse(text) }.getOrNull()?.takeIf { it.year in FIRST_YEAR..LAST_YEAR }
