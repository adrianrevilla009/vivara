package io.github.adrianrevilla009.vivara.nutrition.adapters.inbound

import io.github.adrianrevilla009.vivara.nutrition.application.Draft
import io.github.adrianrevilla009.vivara.nutrition.application.KeepRecipes
import io.github.adrianrevilla009.vivara.nutrition.application.isBy
import io.github.adrianrevilla009.vivara.nutrition.domain.Content
import io.github.adrianrevilla009.vivara.nutrition.domain.Quantity
import io.github.adrianrevilla009.vivara.nutrition.domain.Recipe
import io.github.adrianrevilla009.vivara.nutrition.domain.RecipeId
import io.github.adrianrevilla009.vivara.nutrition.domain.RecipeName
import io.github.adrianrevilla009.vivara.platform.idempotency.IdempotencyKey
import io.github.adrianrevilla009.vivara.platform.kernel.context.RequestContext
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import java.math.BigDecimal
import java.util.UUID

data class RecipeRequest(
    val name: String?,
    val portions: BigDecimal?,
    val ingredients: List<FoodIntakeMessage?>?,
    val shared: Boolean?,
)

data class RecipeSummary(
    val id: UUID,
    val name: String,
    val portions: BigDecimal,
    val shared: Boolean,
    /** Whether the caller wrote it. */
    val mine: Boolean,
    val perPortion: Map<String, BigDecimal>,
)

data class RecipePage(
    val items: List<RecipeSummary>,
    val nextCursor: String?,
)

data class IngredientResponse(
    val foodId: UUID,
    val name: String,
    val brand: String?,
    val amount: BigDecimal,
    val measure: String,
    val nutrients: Map<String, BigDecimal>,
)

data class RecipeResponse(
    val recipe: RecipeSummary,
    val ingredients: List<IngredientResponse>,
)

/** Implements the recipes of `contracts/openapi/nutrition/v1.yaml`. */
@RestController
class RecipeController(
    private val recipes: KeepRecipes,
) {
    @GetMapping("/v1/recipes")
    fun all(
        context: RequestContext,
        @RequestParam(required = false) cursor: String?,
    ): RecipePage {
        val page = recipes.newest(context, cursor?.let { parsed("cursor") { RecipeId.parse(it) } })
        return RecipePage(page.items.map { it.toSummary(context) }, page.next?.value)
    }

    @PostMapping("/v1/recipes")
    @ResponseStatus(HttpStatus.CREATED)
    fun add(
        context: RequestContext,
        @RequestHeader("Idempotency-Key") key: String,
        @RequestBody request: RecipeRequest,
    ): LoggedResponse {
        val attempt = parsed("Idempotency-Key") { IdempotencyKey(key) }
        return LoggedResponse(
            recipes.add(context, attempt, request.toDraft()).orRefuse("recipe", foods = "/ingredients").value,
        )
    }

    @GetMapping("/v1/recipes/{id}")
    fun find(
        context: RequestContext,
        @PathVariable id: String,
        @RequestParam(required = false) portions: String?,
    ): RecipeResponse {
        val wanted = portions?.let { parsed("portions") { Quantity.of(it.toBigDecimal()) } }
        val recipe = recipes.find(context, recipeId(id), wanted).orRefuse("recipe")
        return RecipeResponse(recipe.toSummary(context), recipe.ingredients.map { it.toResponse() })
    }

    @DeleteMapping("/v1/recipes/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun remove(
        context: RequestContext,
        @PathVariable id: String,
    ) = recipes.remove(context, recipeId(id)).orRefuse("recipe")

    private fun recipeId(id: String) = parsed("id") { RecipeId.parse(id) }
}

private fun RecipeRequest.toDraft(): Draft {
    val foods = ingredients.orEmpty()
    if (foods.size !in 1..Recipe.MOST_INGREDIENTS) {
        throw violation("/ingredients", "must be 1 to ${Recipe.MOST_INGREDIENTS} foods")
    }
    return Draft(
        name = name?.let(RecipeName::of).orWrong("/name"),
        portions = portions?.let(Quantity::of).orWrong("/portions"),
        ingredients = foods.mapIndexed { at, food -> food.orWrong("/ingredients/$at").toIntake("/ingredients/$at") },
        shared = shared ?: false,
    )
}

private fun Recipe.toSummary(context: RequestContext) =
    RecipeSummary(id.value, "$name", portions.value, shared, isBy(context), perPortion.toMessage())

private fun Content.Food.toResponse() =
    IngredientResponse(id.value, name, brand, quantity.value, measure.name, nutrients.rounded().toMessage())
