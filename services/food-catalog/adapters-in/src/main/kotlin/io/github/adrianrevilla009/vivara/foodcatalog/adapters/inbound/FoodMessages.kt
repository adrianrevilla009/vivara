package io.github.adrianrevilla009.vivara.foodcatalog.adapters.inbound

import io.github.adrianrevilla009.vivara.foodcatalog.domain.Barcode
import io.github.adrianrevilla009.vivara.foodcatalog.domain.Basis
import io.github.adrianrevilla009.vivara.foodcatalog.domain.Food
import io.github.adrianrevilla009.vivara.foodcatalog.domain.FoodFacts
import io.github.adrianrevilla009.vivara.foodcatalog.domain.InvalidNutrition
import io.github.adrianrevilla009.vivara.foodcatalog.domain.Label
import io.github.adrianrevilla009.vivara.foodcatalog.domain.Nutrient
import io.github.adrianrevilla009.vivara.foodcatalog.domain.Nutrition
import io.github.adrianrevilla009.vivara.foodcatalog.domain.Origin
import io.github.adrianrevilla009.vivara.foodcatalog.domain.Serving
import io.github.adrianrevilla009.vivara.platform.errors.FieldViolation
import io.github.adrianrevilla009.vivara.platform.errors.ValidationException
import io.github.adrianrevilla009.vivara.platform.kernel.Outcome
import java.math.BigDecimal
import java.util.UUID

data class ServingMessage(
    val label: String?,
    val amount: BigDecimal?,
)

data class AddFoodRequest(
    val name: String?,
    val brand: String?,
    val barcode: String?,
    val basis: String?,
    val nutrition: Map<String, BigDecimal?>?,
    val servings: List<ServingMessage?>?,
    val shared: Boolean?,
)

data class AddedResponse(
    val id: UUID,
)

data class OriginMessage(
    /** The source of a global food, or OWN. */
    val source: String,
    val sourceId: String?,
    val licence: String?,
    val shared: Boolean?,
)

data class FoodResponse(
    val id: UUID,
    val name: String,
    val otherName: String?,
    val brand: String?,
    val barcode: String?,
    val basis: String,
    val nutrition: Map<String, BigDecimal>,
    val servings: List<ServingMessage>,
    val origin: OriginMessage,
)

data class FoodListResponse(
    val items: List<FoodResponse>,
)

internal fun Food.toResponse() =
    FoodResponse(
        id = id.value,
        name = facts.name.value,
        otherName = facts.otherName?.value,
        brand = facts.brand?.value,
        barcode = facts.barcode?.value,
        basis = facts.basis.name,
        nutrition = facts.nutrition.amounts.mapKeys { it.key.key },
        servings = facts.servings.map { ServingMessage(it.label.value, it.amount) },
        origin =
            when (val from = origin) {
                is Origin.Global -> OriginMessage(from.source.name, from.sourceId, from.source.licence, null)
                is Origin.Own -> OriginMessage("OWN", null, null, from.shared)
            },
    )

/** Throws a validation problem that points at the first field that is wrong. */
internal fun AddFoodRequest.toFacts() =
    FoodFacts(
        name = name?.let(Label::of).orWrong("/name"),
        brand = brand?.let { Label.of(it).orWrong("/brand") },
        barcode = barcode?.let { Barcode.of(it).orWrong("/barcode") },
        basis = Basis.entries.find { it.name == (basis ?: Basis.G.name) }.orWrong("/basis"),
        nutrition = nutrition.orEmpty().toNutrition(),
        servings =
            servings
                .orEmpty()
                .takeIf { it.size <= Serving.LIMIT }
                .orWrong("/servings", "must have at most ${Serving.LIMIT} entries")
                .mapIndexed { index, serving -> serving.toServing("/servings/$index") },
    )

private fun Map<String, BigDecimal?>.toNutrition(): Nutrition {
    val amounts =
        entries.associate { (key, amount) ->
            Nutrient.ofKey(key).orWrong("/nutrition", "has a nutrient that does not exist") to
                amount.orWrong("/nutrition/$key")
        }
    return when (val result = Nutrition.per100(amounts)) {
        is Outcome.Success -> result.value
        is Outcome.Failure -> throw violation("/nutrition", message(result.error))
    }
}

private fun message(problem: InvalidNutrition) =
    when (problem) {
        InvalidNutrition.UNREADABLE -> "has a number with too many digits"
        InvalidNutrition.NEGATIVE -> "must not be negative"
        InvalidNutrition.TOO_HIGH -> "has more of a nutrient than 100 g can hold"
        InvalidNutrition.NO_ENERGY -> "needs energyKcal"
        InvalidNutrition.PART_ABOVE_WHOLE -> "has more sugar than carbohydrate or more saturated fat than fat"
        InvalidNutrition.MORE_THAN_THE_WHOLE -> "adds up to more than 100 g"
    }

private fun ServingMessage?.toServing(pointer: String): Serving {
    val label = this?.label?.let(Label::of).orWrong("$pointer/label")
    return this?.amount?.let { Serving.of(label, it) }.orWrong("$pointer/amount")
}

private fun <T : Any> T?.orWrong(
    pointer: String,
    message: String = "is missing or not valid",
): T = this ?: throw violation(pointer, message)

private fun violation(
    pointer: String,
    message: String,
) = ValidationException(listOf(FieldViolation(pointer, message)))
