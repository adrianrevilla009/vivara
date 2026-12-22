package io.github.adrianrevilla009.vivara.nutrition.application

import io.github.adrianrevilla009.vivara.nutrition.domain.FoodId
import io.github.adrianrevilla009.vivara.nutrition.domain.Measure
import io.github.adrianrevilla009.vivara.nutrition.domain.NutrientKey
import io.github.adrianrevilla009.vivara.nutrition.domain.Nutrients
import io.github.adrianrevilla009.vivara.nutrition.domain.Quantity
import io.github.adrianrevilla009.vivara.nutrition.domain.RecipeId
import io.github.adrianrevilla009.vivara.nutrition.domain.RecipeName
import io.github.adrianrevilla009.vivara.platform.idempotency.IdempotencyKey
import io.github.adrianrevilla009.vivara.platform.kernel.Outcome
import io.github.adrianrevilla009.vivara.platform.kernel.context.Actor
import io.github.adrianrevilla009.vivara.platform.kernel.context.RequestContext
import io.github.adrianrevilla009.vivara.platform.kernel.getOrNull
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.kernel.id.UuidV7
import io.github.adrianrevilla009.vivara.platform.testing.time.SteppableTimeSource
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.math.BigDecimal
import java.time.Duration
import java.time.Instant

class KeepRecipesTest {
    private val time = SteppableTimeSource(Instant.parse("2026-12-01T12:00:00Z"))
    private val notebook = Notebook().apply { agreed = null }
    private val cupboard = Cupboard()
    private val bread =
        CatalogFood(
            FoodId(UuidV7.generate()),
            "Bread",
            null,
            Measure.G,
            Nutrients(mapOf(NutrientKey.ENERGY to BigDecimal("250"))),
            mapOf("slice" to quantity("30")),
        )
    private var catalogIsDown = false
    private var asked = 0
    private val recipes =
        KeepRecipes(
            notebook,
            notebook,
            {
                asked++
                if (catalogIsDown) error("The catalog is down") else bread.takeIf { food -> food.id == it }
            },
            cupboard,
            time,
        )
    private val gym = TenantId.new()
    private val ana = RequestContext(gym, Actor.User(ActorId.new()))
    private val coach = RequestContext(gym, Actor.User(ActorId.new()), permissions = setOf(FOODS_MANAGE))
    private var keys = 0

    private fun quantity(amount: String) = Quantity.of(BigDecimal(amount))!!

    private fun slices(label: String = "slice") = Intake.Food(bread.id, Helping.Servings(label, quantity("4")))

    private fun draft(
        shared: Boolean = false,
        vararg foods: Intake.Food = arrayOf(slices()),
    ) = Draft(RecipeName.of("Toast")!!, quantity("2"), foods.toList(), shared)

    private fun add(
        context: RequestContext,
        draft: Draft,
    ): Outcome<Refusal, RecipeId> {
        time.advance(Duration.ofMillis(1))
        return recipes.add(context, IdempotencyKey("request-${++keys}"), draft)
    }

    @Test
    fun `a recipe keeps its foods and can be cooked for more people`() {
        val id = add(ana, draft()).getOrNull()!!

        val toast = recipes.find(ana, id, null).getOrNull()!!
        toast.ingredients.map { "${it.name} ${it.quantity}" } shouldContainExactly listOf("Bread 120")
        toast.perPortion[NutrientKey.ENERGY] shouldBe BigDecimal("150")
        toast.isBy(ana) shouldBe true
        toast.isBy(coach) shouldBe false
        recipes.find(ana, id, quantity("6")).getOrNull()!!.let { "${it.ingredients.single().quantity}" } shouldBe "360"
        recipes.find(ana, id, quantity("10000")) shouldBe Outcome.failure(Refusal.WRONG_AMOUNT)
        recipes.find(ana, RecipeId(UuidV7.generate()), null) shouldBe Outcome.failure(Refusal.NOT_FOUND)
    }

    @Test
    fun `the catalog is asked once for a food that comes twice`() {
        val id = add(ana, draft(false, slices(), slices())).getOrNull()!!

        recipes
            .find(ana, id, null)
            .getOrNull()!!
            .ingredients.size shouldBe 2
        asked shouldBe 1
    }

    @Test
    fun `only who manages foods shares and withdraws for everybody`() {
        add(ana, draft(shared = true)) shouldBe Outcome.failure(Refusal.NOT_ALLOWED)
        val shared = add(coach, draft(shared = true)).getOrNull()!!

        recipes.remove(ana, shared) shouldBe Outcome.failure(Refusal.NOT_ALLOWED)
        recipes.remove(coach, shared) shouldBe Outcome.success(Unit)
        recipes.remove(coach, shared) shouldBe Outcome.failure(Refusal.NOT_FOUND)
    }

    @Test
    fun `a recipe of foods that do not exist is refused`() {
        val unknown = Intake.Food(FoodId(UuidV7.generate()), Helping.Measured(quantity("1")))

        add(ana, draft(false, slices(), unknown)) shouldBe Outcome.failure(Refusal.FOOD_NOT_FOUND)
        add(ana, draft(false, slices("loaf"))) shouldBe Outcome.failure(Refusal.NO_SUCH_SERVING)
        cupboard.recipes.size shouldBe 0
    }

    @Test
    fun `repeating a request adds one recipe, although the catalog is down`() {
        val key = IdempotencyKey("attempt-1")
        val first = recipes.add(ana, key, draft())
        catalogIsDown = true

        recipes.add(ana, key, draft()) shouldBe first
        recipes.add(ana, key, draft().copy(portions = quantity("3"))) shouldBe Outcome.failure(Refusal.KEY_REUSED)
        cupboard.recipes.size shouldBe 1
    }

    @Test
    fun `recipes come in pages, newest first, up to a limit`() {
        val ids = List(KeepRecipes.MOST_PER_PERSON) { add(ana, draft()).getOrNull()!! }
        add(ana, draft()) shouldBe Outcome.failure(Refusal.LIMIT_REACHED)

        val pages =
            generateSequence(recipes.newest(ana, null)) { page ->
                page.next?.let { recipes.newest(ana, RecipeId.parse(it.value)) }
            }.toList()

        pages.flatMap { it.items }.map { it.id } shouldContainExactly ids.reversed()
        pages.first().items.size shouldBe KeepRecipes.PAGE
        pages.last().items.size shouldBe 0
    }
}
