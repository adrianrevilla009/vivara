package io.github.adrianrevilla009.vivara.nutrition.application

import io.github.adrianrevilla009.vivara.nutrition.domain.Content
import io.github.adrianrevilla009.vivara.nutrition.domain.DailyGoal
import io.github.adrianrevilla009.vivara.nutrition.domain.Entry
import io.github.adrianrevilla009.vivara.nutrition.domain.EntryId
import io.github.adrianrevilla009.vivara.nutrition.domain.FoodId
import io.github.adrianrevilla009.vivara.nutrition.domain.Meal
import io.github.adrianrevilla009.vivara.nutrition.domain.Measure
import io.github.adrianrevilla009.vivara.nutrition.domain.NutrientKey
import io.github.adrianrevilla009.vivara.nutrition.domain.Nutrients
import io.github.adrianrevilla009.vivara.nutrition.domain.Quantity
import io.github.adrianrevilla009.vivara.nutrition.domain.Recipe
import io.github.adrianrevilla009.vivara.nutrition.domain.RecipeId
import io.github.adrianrevilla009.vivara.nutrition.domain.RecipeName
import io.github.adrianrevilla009.vivara.nutrition.domain.Target
import io.github.adrianrevilla009.vivara.platform.idempotency.Fingerprint
import io.github.adrianrevilla009.vivara.platform.idempotency.IdempotencyKey
import io.github.adrianrevilla009.vivara.platform.kernel.Outcome
import io.github.adrianrevilla009.vivara.platform.kernel.context.Actor
import io.github.adrianrevilla009.vivara.platform.kernel.context.RequestContext
import io.github.adrianrevilla009.vivara.platform.kernel.getOrNull
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.kernel.id.UuidV7
import io.github.adrianrevilla009.vivara.platform.testing.time.SteppableTimeSource
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate

/** One person's diary in memory. */
internal class Notebook :
    Work,
    CommandLog,
    Diary,
    Consents {
    val entries = linkedMapOf<EntryId, Entry>()
    val revisions = mutableMapOf<LocalDate, Long>()
    val askedFor = mutableSetOf<Pair<TenantId?, ActorId>>()
    var agreed: Int? = 1
    private val answers = mutableMapOf<IdempotencyKey, Pair<Fingerprint, String>>()

    override fun <T : Any> run(
        tenant: TenantId,
        person: ActorId,
        work: () -> T,
    ): T {
        askedFor += tenant to person
        return work()
    }

    override fun <T : Any> asPerson(
        person: ActorId,
        work: () -> T,
    ): T {
        askedFor += null to person
        return work()
    }

    override fun once(
        tenant: TenantId,
        key: IdempotencyKey,
        fingerprint: Fingerprint,
        command: () -> Outcome<Refusal, String>,
    ): Outcome<Refusal, String> {
        val earlier = answers[key]
        return when {
            earlier == null -> command().also { new -> new.getOrNull()?.let { answers[key] = fingerprint to it } }
            earlier.first == fingerprint -> Outcome.success(earlier.second)
            else -> Outcome.failure(Refusal.KEY_REUSED)
        }
    }

    override fun open(date: LocalDate) = revisions.merge(date, 1, Long::plus)!!

    override fun on(date: LocalDate) = entries.values.filter { it.date == date }

    override fun find(id: EntryId) = entries[id]

    override fun add(entries: List<Entry>) = entries.forEach { this.entries[it.id] = it }

    override fun replace(entry: Entry) {
        entries[entry.id] = entry
    }

    override fun remove(id: EntryId) {
        entries.remove(id)
    }

    override fun agreedTo() = agreed

    override fun record(
        person: ActorId,
        version: Int?,
        at: Instant,
    ) {
        agreed = version
    }
}

/** Targets and recipes in memory. */
internal class Cupboard :
    Targets,
    Recipes {
    val targets = sortedMapOf<LocalDate, DailyGoal?>()
    val recipes = mutableListOf<Recipe>()
    private var revision = 0L

    override fun on(date: LocalDate) =
        targets.entries
            .lastOrNull { (from, goal) -> from <= date && goal != null }
            ?.let { (from, goal) -> Target(from, goal!!) }

    override fun put(
        from: LocalDate,
        goal: DailyGoal?,
    ): Long? =
        if (goal == null && targets[from] == null) {
            null
        } else {
            targets[from] = goal
            ++revision
        }

    override fun newest(
        before: RecipeId?,
        limit: Int,
    ) = recipes.reversed().filter { before == null || "${it.id}" < "$before" }.take(limit)

    override fun find(id: RecipeId) = recipes.find { it.id == id }

    override fun count(author: ActorId) = recipes.count { it.author == author }

    override fun add(recipe: Recipe) {
        recipes += recipe
    }

    override fun remove(id: RecipeId) {
        recipes.removeAll { it.id == id }
    }
}

class KeepDiaryTest {
    private val time = SteppableTimeSource(Instant.parse("2026-12-01T12:00:00Z"))
    private val notebook = Notebook()
    private val cupboard = Cupboard()
    private val events = mutableListOf<DayChanged>()
    private val reads = mutableListOf<String>()
    private var catalogIsDown = false
    private val shelf = mutableMapOf<FoodId, CatalogFood>()
    private val diary =
        KeepDiary(
            notebook,
            notebook,
            { if (catalogIsDown) error("The catalog is down") else shelf[it] },
            Book(
                notebook,
                notebook,
                events::add,
                { _, reader, person -> reads += "$reader reads $person" },
                cupboard,
                cupboard,
            ),
            time,
        )
    private val ana = ActorId.new()
    private val context = RequestContext(TenantId.new(), Actor.User(ana))
    private val monday = LocalDate.of(2026, 11, 30)
    private val tuesday = monday.plusDays(1)
    private val bread =
        CatalogFood(
            FoodId(UuidV7.generate()),
            "Bread",
            "Casa",
            Measure.G,
            Nutrients(mapOf(NutrientKey.ENERGY to BigDecimal("250"))),
            mapOf("slice" to quantity("30")),
        ).also { shelf[it.id] = it }
    private val pizza = Content.Quick.of("Pizza", mapOf(NutrientKey.ENERGY to BigDecimal("800")))!!
    private var keys = 0

    private fun quantity(amount: String) = Quantity.of(BigDecimal(amount))!!

    private fun key() = IdempotencyKey("request-${++keys}")

    private fun grams(amount: String) = Intake.Food(bread.id, Helping.Measured(quantity(amount)))

    private fun slices(
        count: String,
        label: String = "slice",
    ) = Intake.Food(bread.id, Helping.Servings(label, quantity(count)))

    private fun log(
        intake: Intake,
        meal: Meal = Meal.BREAKFAST,
        date: LocalDate = monday,
    ) = diary.log(context, key(), date, meal, intake)

    private fun energy(date: LocalDate = monday) =
        diary
            .day(context, date)
            .totals.nutrients[NutrientKey.ENERGY]
            ?.toPlainString()

    @Test
    fun `a day adds up what was eaten in grams, servings and by hand`() {
        log(grams("100"))
        log(slices("1.5"))
        log(Intake.Quick(pizza), Meal.DINNER)

        val day = diary.day(context, monday)
        energy() shouldBe "1162.5"
        day.entries.map { it.meal } shouldContainExactly listOf(Meal.BREAKFAST, Meal.BREAKFAST, Meal.DINNER)
        (day.entries[1].content as Content.Food).quantity shouldBe quantity("45")
        day.entries.map { it.loggedAt }.distinct() shouldContainExactly listOf(time.now())
        day.canLog shouldBe true
        notebook.askedFor shouldBe setOf(context.tenantId to ana)
        reads.distinct() shouldContainExactly listOf("${context.actor} reads $ana")
    }

    @Test
    fun `every change tells the new state of the day`() {
        val id = log(grams("100")).getOrNull()!!
        diary.change(context, id, Change(Meal.LUNCH, quantity("200")))
        diary.remove(context, id)

        events.map {
            "${it.date} ${it.revision} ${it.entries} ${it.totals.nutrients[NutrientKey.ENERGY]}"
        } shouldContainExactly
            listOf("2026-11-30 1 1 250", "2026-11-30 2 1 500", "2026-11-30 3 0 null")
        events.map { it.tenant to it.person }.distinct() shouldContainExactly listOf(context.tenantId to ana)
    }

    @Test
    fun `a correction in the catalog does not rewrite the past`() {
        log(grams("100"))
        shelf[bread.id] = bread.copy(name = "Loaf", perBase = Nutrients(mapOf(NutrientKey.ENERGY to BigDecimal("1"))))

        energy() shouldBe "250"
        val content =
            diary
                .day(context, monday)
                .entries
                .single()
                .content as Content.Food
        content.name shouldBe "Bread"
    }

    @Test
    fun `without the consent the diary can be read and emptied, no more`() {
        val id = log(grams("100")).getOrNull()!!
        FollowConsents(notebook, notebook).record(ana, null, time.now())
        events.clear()

        log(grams("100")) shouldBe Outcome.failure(Refusal.NO_CONSENT)
        diary.copy(context, key(), tuesday, Copy(monday)) shouldBe Outcome.failure(Refusal.NO_CONSENT)
        diary.change(context, id, Change(Meal.LUNCH)) shouldBe Outcome.failure(Refusal.NO_CONSENT)
        events.shouldBeEmpty()
        notebook.revisions shouldBe mapOf(monday to 1L)
        diary.day(context, monday).let { it.canLog to it.entries.size } shouldBe (false to 1)
        diary.remove(context, id) shouldBe Outcome.success(Unit)
        notebook.entries.size shouldBe 0
        notebook.askedFor.last() shouldBe (null to ana)
    }

    @Test
    fun `what cannot be logged is refused`() {
        val unknown = Intake.Food(FoodId(UuidV7.generate()), Helping.Measured(quantity("1")))

        log(unknown) shouldBe Outcome.failure(Refusal.FOOD_NOT_FOUND)
        log(slices("1", "loaf")) shouldBe Outcome.failure(Refusal.NO_SUCH_SERVING)
        log(slices("9999")) shouldBe Outcome.failure(Refusal.WRONG_AMOUNT)
        events.shouldBeEmpty()
    }

    @Test
    fun `an entry changes only in ways that fit it`() {
        val food = log(grams("100")).getOrNull()!!
        val quick = log(Intake.Quick(pizza)).getOrNull()!!
        val half = Content.Quick.of("Half a pizza", mapOf(NutrientKey.ENERGY to BigDecimal("400")))!!

        diary.change(context, food, Change(Meal.SNACK)) shouldBe Outcome.success(Unit)
        notebook.entries.getValue(food).let { it.meal to it.content.nutrients[NutrientKey.ENERGY]?.toInt() } shouldBe
            (Meal.SNACK to 250)
        diary.change(context, quick, Change(Meal.LUNCH, quick = half)) shouldBe Outcome.success(Unit)
        diary.change(context, quick, Change(Meal.DINNER)) shouldBe Outcome.success(Unit)
        notebook.entries.getValue(quick).content shouldBe half
        diary.change(context, food, Change(Meal.LUNCH, quick = half)) shouldBe Outcome.failure(Refusal.WRONG_AMOUNT)
        diary.change(context, quick, Change(Meal.LUNCH, quantity("1"))) shouldBe Outcome.failure(Refusal.WRONG_AMOUNT)
        val gone = EntryId(UuidV7.generate())
        diary.change(context, gone, Change(Meal.LUNCH)) shouldBe Outcome.failure(Refusal.NOT_FOUND)
        diary.remove(context, gone) shouldBe Outcome.failure(Refusal.NOT_FOUND)
    }

    @Test
    fun `a day or one of its meals is copied, the original stays`() {
        log(grams("100"))
        log(Intake.Quick(pizza), Meal.DINNER)

        diary.copy(context, key(), tuesday, Copy(monday)) shouldBe Outcome.success(2)
        energy(tuesday) shouldBe "1050"
        diary.copy(context, key(), tuesday, Copy(monday, Meal.DINNER, asMeal = Meal.LUNCH)) shouldBe Outcome.success(1)
        diary.day(context, tuesday).entries.map { it.meal } shouldContainExactly
            listOf(Meal.BREAKFAST, Meal.DINNER, Meal.LUNCH)
        energy() shouldBe "1050"
        diary.copy(context, key(), tuesday, Copy(monday, Meal.SNACK)) shouldBe Outcome.success(0)
        notebook.entries.size shouldBe 5
    }

    @Test
    fun `repeating a request logs once`() {
        val key = key()
        val first = diary.log(context, key, monday, Meal.LUNCH, grams("100"))

        diary.log(context, key, monday, Meal.LUNCH, grams("100")) shouldBe first
        diary.log(context, key, monday, Meal.LUNCH, grams("200")) shouldBe Outcome.failure(Refusal.KEY_REUSED)
        diary.log(context, key, tuesday, Meal.LUNCH, grams("100")) shouldBe Outcome.failure(Refusal.KEY_REUSED)
        notebook.entries.size shouldBe 1

        catalogIsDown = true
        diary.log(context, key, monday, Meal.LUNCH, grams("100")) shouldBe first
        shouldThrow<IllegalStateException> { log(grams("100")) }
        catalogIsDown = false
        shelf.clear()
        diary.log(context, key, monday, Meal.LUNCH, grams("100")) shouldBe first
        notebook.entries.size shouldBe 1
    }

    @Test
    fun `portions of a recipe are logged like a food`() {
        val bread = Content.Food(bread.id, "Bread", null, quantity("200"), Measure.G, bread.perBase)
        val toast =
            Recipe(RecipeId(UuidV7.generate()), RecipeName.of("Toast")!!, quantity("4"), listOf(bread), ana, false)
        cupboard.add(toast)

        val id = log(Intake.Dish(toast.id, quantity("2"))).getOrNull()!!
        cupboard.remove(toast.id)

        energy() shouldBe "250"
        diary.change(context, id, Change(Meal.LUNCH, quantity("3"))) shouldBe Outcome.success(Unit)
        energy() shouldBe "375"
        diary.change(context, id, Change(Meal.LUNCH, quick = pizza)) shouldBe Outcome.failure(Refusal.WRONG_AMOUNT)
        log(Intake.Dish(toast.id, quantity("2"))) shouldBe Outcome.failure(Refusal.RECIPE_NOT_FOUND)
    }

    @Test
    fun `an agreement to an older text is none`() {
        notebook.agreed = CONSENT_VERSION - 1

        diary.day(context, monday).canLog shouldBe false
        log(Intake.Quick(pizza)) shouldBe Outcome.failure(Refusal.NO_CONSENT)
    }

    @Test
    fun `a day has a limit`() {
        repeat(KeepDiary.MOST_PER_DAY) { log(Intake.Quick(pizza)).getOrNull()!! }

        log(Intake.Quick(pizza)) shouldBe Outcome.failure(Refusal.DAY_FULL)
        diary.copy(context, key(), monday, Copy(monday)) shouldBe Outcome.failure(Refusal.DAY_FULL)
        diary.copy(context, key(), tuesday, Copy(monday)) shouldBe Outcome.success(KeepDiary.MOST_PER_DAY)
    }
}
