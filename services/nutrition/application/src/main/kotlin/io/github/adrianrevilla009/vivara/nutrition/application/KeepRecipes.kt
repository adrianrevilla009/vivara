package io.github.adrianrevilla009.vivara.nutrition.application

import io.github.adrianrevilla009.vivara.nutrition.domain.Content
import io.github.adrianrevilla009.vivara.nutrition.domain.FoodId
import io.github.adrianrevilla009.vivara.nutrition.domain.Quantity
import io.github.adrianrevilla009.vivara.nutrition.domain.Recipe
import io.github.adrianrevilla009.vivara.nutrition.domain.RecipeId
import io.github.adrianrevilla009.vivara.nutrition.domain.RecipeName
import io.github.adrianrevilla009.vivara.platform.idempotency.Fingerprint
import io.github.adrianrevilla009.vivara.platform.idempotency.IdempotencyKey
import io.github.adrianrevilla009.vivara.platform.kernel.Outcome
import io.github.adrianrevilla009.vivara.platform.kernel.context.Permission
import io.github.adrianrevilla009.vivara.platform.kernel.context.RequestContext
import io.github.adrianrevilla009.vivara.platform.kernel.flatMap
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.UuidV7
import io.github.adrianrevilla009.vivara.platform.kernel.map
import io.github.adrianrevilla009.vivara.platform.kernel.paging.Cursor
import io.github.adrianrevilla009.vivara.platform.kernel.paging.Page
import io.github.adrianrevilla009.vivara.platform.kernel.time.TimeSource
import java.util.Optional

/** Lets staff share foods, and recipes made of them, with the whole tenant. */
val FOODS_MANAGE = Permission("foods:manage")

/** Recipes the person in the transaction may see: their own and shared ones. */
interface Recipes {
    /** Newest first, older than [before]. */
    fun newest(
        before: RecipeId?,
        limit: Int,
    ): List<Recipe>

    fun find(id: RecipeId): Recipe?

    fun count(author: ActorId): Int

    fun add(recipe: Recipe)

    fun remove(id: RecipeId)
}

/** A recipe as somebody writes it down. */
data class Draft(
    val name: RecipeName,
    val portions: Quantity,
    val ingredients: List<Intake.Food>,
    val shared: Boolean,
)

/** Whether the caller wrote it. */
fun Recipe.isBy(context: RequestContext): Boolean = author == context.person

/** A recipe says nothing about the health of a person, so it needs no consent; logging it does. */
class KeepRecipes(
    private val work: Work,
    private val log: CommandLog,
    private val catalog: Catalog,
    private val recipes: Recipes,
    time: TimeSource,
) {
    private val ids = UuidV7(time)

    /** Newest first; the cursor is the last id of the page. */
    fun newest(
        context: RequestContext,
        before: RecipeId?,
    ): Page<Recipe> =
        work.within(context) {
            val found = recipes.newest(before, PAGE)
            Page(found, found.takeIf { it.size == PAGE }?.last()?.let { Cursor("${it.id}") })
        }

    /** For its own number of portions, or for [portions]. */
    fun find(
        context: RequestContext,
        id: RecipeId,
        portions: Quantity?,
    ): Outcome<Refusal, Recipe> {
        val recipe = work.within(context) { Optional.ofNullable(recipes.find(id)) }.orElse(null)
        val scaled = if (portions == null) recipe else recipe?.scaledTo(portions)
        return when {
            scaled != null -> Outcome.success(scaled)
            recipe == null -> Outcome.failure(Refusal.NOT_FOUND)
            else -> Outcome.failure(Refusal.WRONG_AMOUNT)
        }
    }

    fun add(
        context: RequestContext,
        key: IdempotencyKey,
        draft: Draft,
    ): Outcome<Refusal, RecipeId> {
        if (draft.shared && FOODS_MANAGE !in context.permissions) return Outcome.failure(Refusal.NOT_ALLOWED)
        // Opened inside: a repeated request gets its first answer although the catalog is down or a food gone.
        val answer = runCatching { foodsOf(draft) }
        return work
            .within(context) {
                log.once(context.tenantId, key, Fingerprint.of(context.actor, "add-recipe", "$draft")) {
                    answer.getOrThrow().flatMap { store(context, draft, it) }
                }
            }.map(RecipeId::parse)
    }

    /** What was logged with it stays in the diaries. */
    fun remove(
        context: RequestContext,
        id: RecipeId,
    ): Outcome<Refusal, Unit> =
        work.within(context) {
            val recipe = recipes.find(id)
            when {
                recipe == null -> Outcome.failure(Refusal.NOT_FOUND)
                recipe.shared && FOODS_MANAGE !in context.permissions -> Outcome.failure(Refusal.NOT_ALLOWED)
                else -> Outcome.success(recipes.remove(id))
            }
        }

    private fun foodsOf(draft: Draft): Outcome<Refusal, List<Content.Food>> {
        val known = mutableMapOf<FoodId, CatalogFood?>()
        val once = Catalog { id -> known.getOrPut(id) { catalog.find(id) } }
        val none: Outcome<Refusal, List<Content.Food>> = Outcome.success(emptyList())
        return draft.ingredients.fold(none) { all, next ->
            all.flatMap { foods -> once.foodOf(next).map { foods + it } }
        }
    }

    private fun store(
        context: RequestContext,
        draft: Draft,
        foods: List<Content.Food>,
    ): Outcome<Refusal, String> =
        if (recipes.count(context.person) >= MOST_PER_PERSON) {
            Outcome.failure(Refusal.LIMIT_REACHED)
        } else {
            val id = RecipeId(ids.next())
            recipes.add(Recipe(id, draft.name, draft.portions, foods, context.person, draft.shared))
            Outcome.success("$id")
        }

    companion object {
        const val MOST_PER_PERSON = 200
        const val PAGE = 50
    }
}
