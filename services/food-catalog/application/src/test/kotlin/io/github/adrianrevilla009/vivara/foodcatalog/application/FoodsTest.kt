package io.github.adrianrevilla009.vivara.foodcatalog.application

import io.github.adrianrevilla009.vivara.foodcatalog.domain.Barcode
import io.github.adrianrevilla009.vivara.foodcatalog.domain.Food
import io.github.adrianrevilla009.vivara.foodcatalog.domain.FoodFacts
import io.github.adrianrevilla009.vivara.foodcatalog.domain.FoodId
import io.github.adrianrevilla009.vivara.foodcatalog.domain.Label
import io.github.adrianrevilla009.vivara.foodcatalog.domain.Nutrient
import io.github.adrianrevilla009.vivara.foodcatalog.domain.Nutrition
import io.github.adrianrevilla009.vivara.foodcatalog.domain.Origin
import io.github.adrianrevilla009.vivara.foodcatalog.domain.Source
import io.github.adrianrevilla009.vivara.platform.idempotency.Fingerprint
import io.github.adrianrevilla009.vivara.platform.idempotency.IdempotencyKey
import io.github.adrianrevilla009.vivara.platform.kernel.Outcome
import io.github.adrianrevilla009.vivara.platform.kernel.context.Actor
import io.github.adrianrevilla009.vivara.platform.kernel.context.RequestContext
import io.github.adrianrevilla009.vivara.platform.kernel.getOrNull
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.kernel.id.UuidV7
import io.github.adrianrevilla009.vivara.platform.kernel.time.TimeSource
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.time.Instant

/** Holds foods in memory and remembers for whom it was asked. */
private class Shelf :
    Work,
    CommandLog,
    Foods,
    OwnFoods,
    Trail {
    val foods = mutableListOf<Food>()
    val trail = mutableListOf<String>()
    val askedFor = mutableSetOf<Pair<TenantId, ActorId>>()
    private val answers = mutableMapOf<IdempotencyKey, Pair<Fingerprint, String>>()

    override fun <T : Any> run(
        tenant: TenantId,
        person: ActorId,
        work: () -> T,
    ): T {
        askedFor += tenant to person
        return work()
    }

    override fun <T : Any> asPlatform(work: () -> T): T = work()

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

    override fun count(author: ActorId) = foods.count { (it.origin as? Origin.Own)?.author == author }

    override fun search(
        text: SearchText,
        limit: Int,
    ) = foods
        .filter {
            "$text" in
                it.facts.name.value
                    .lowercase()
        }.take(limit)

    override fun find(id: FoodId) = foods.find { it.id == id }

    override fun withBarcode(barcode: Barcode) = foods.find { it.facts.barcode == barcode }

    override fun add(food: Food) {
        foods += food
    }

    override fun remove(id: FoodId) {
        foods.removeAll { it.id == id }
    }

    override fun record(
        tenant: TenantId,
        actor: Actor,
        action: String,
        food: FoodId,
    ) {
        trail += "$action $food"
    }
}

class FoodsTest {
    private val shelf = Shelf()
    private val find = FindFoods(shelf, shelf)
    private val manage = ManageOwnFoods(shelf, shelf, shelf, shelf, shelf, TimeSource.system())
    private val ana = ActorId.new()
    private val client = RequestContext(TenantId.new(), Actor.User(ana))
    private val staff = client.copy(permissions = setOf(FOODS_MANAGE))
    private val key = IdempotencyKey("attempt-1")
    private val stew =
        FoodFacts(
            Label.of("Lentil stew")!!,
            barcode = Barcode.of("8480000109262"),
            nutrition = Nutrition.per100(mapOf(Nutrient.ENERGY to 90.toBigDecimal())).getOrNull()!!,
        )

    @Test
    fun `search text is plain words, and needs at least two characters`() {
        SearchText.of(" Plátano,  de CANARIAS! ")?.words shouldBe listOf("platano", "de", "canarias")
        SearchText.of("7 Up")?.words shouldBe listOf("7", "up")
        listOf("", "a", " , !", "x".repeat(SearchText.MAX_LENGTH + 1)).forEach { SearchText.of(it).shouldBeNull() }
        SearchText.of("x".repeat(SearchText.MAX_LENGTH))?.words?.size shouldBe 1
        SearchText.of("a b c d e f g h i j")?.words?.size shouldBe 8
    }

    @Test
    fun `an own food is found again by its person`() {
        val id = manage.add(client, key, stew, shared = false).getOrNull()!!

        find.find(client, id)?.origin shouldBe Origin.Own(client.tenantId, ana, shared = false)
        find.search(client, SearchText.of("stew")!!, 5).map { it.id } shouldContainExactly listOf(id)
        find.withBarcode(client, stew.barcode!!)?.id shouldBe id
        find.find(client, FoodId(UuidV7.generate())).shouldBeNull()
        find.withBarcode(client, Barcode.of("96385074")!!).shouldBeNull()
        shelf.askedFor shouldBe setOf(client.tenantId to ana)
        shelf.trail.shouldBeEmpty()
    }

    @Test
    fun `a repeated attempt adds one food, and its key is not for another`() {
        val first = manage.add(client, key, stew, shared = false)

        manage.add(client, key, stew, shared = false) shouldBe first
        manage.add(client, key, stew.copy(brand = Label.of("Casa")), shared = false) shouldBe
            Outcome.failure(Refusal.KEY_REUSED)
        shelf.foods.size shouldBe 1
    }

    @Test
    fun `one person can have only so many foods, and may try again after removing one`() {
        val origin = Origin.Own(client.tenantId, ana, shared = false)
        repeat(ManageOwnFoods.MOST_PER_PERSON) { shelf.foods += Food(FoodId(UuidV7.generate()), stew, origin) }

        manage.add(client, key, stew, shared = false) shouldBe Outcome.failure(Refusal.LIMIT_REACHED)
        shelf.foods.removeLast()
        manage.add(client, key, stew, shared = false).getOrNull().shouldNotBeNull()
    }

    @Test
    fun `sharing with the tenant takes a permission and is recorded`() {
        manage.add(client, key, stew, shared = true) shouldBe Outcome.failure(Refusal.NOT_ALLOWED)
        val id = manage.add(staff, key, stew, shared = true).getOrNull()!!

        manage.remove(client, id) shouldBe Outcome.failure(Refusal.NOT_ALLOWED)
        manage.remove(staff, id) shouldBe Outcome.success(Unit)
        shelf.foods.shouldBeEmpty()
        shelf.trail shouldContainExactly listOf("food.shared $id", "food.removed $id")
    }

    @Test
    fun `people remove their own foods, never global ones`() {
        val own = manage.add(client, key, stew, shared = false).getOrNull()!!
        val global = Food(FoodId(UuidV7.generate()), stew, Origin.Global(Source.USDA, "1"))
        shelf.foods += global

        manage.remove(client, own) shouldBe Outcome.success(Unit)
        manage.remove(client, own) shouldBe Outcome.failure(Refusal.NOT_FOUND)
        manage.remove(staff, global.id) shouldBe Outcome.failure(Refusal.NOT_ALLOWED)
        shelf.foods shouldContainExactly listOf(global)
        shelf.trail.shouldBeEmpty()
    }

    @Test
    fun `a batch is stored in the order of its ids, as foods of its source`() {
        val stored = mutableListOf<Pair<Food, Instant>>()
        val import =
            ImportFoods(shelf) { foods, at ->
                stored += foods.map { it to at }
                foods.size
            }
        val loadedAt = Instant.parse("2026-12-01T03:00:00Z")

        import.handle(Batch(Source.USDA, loadedAt, mapOf("2" to stew, "1" to stew))) shouldBe 2

        stored.map { (food, _) -> food.origin } shouldContainExactly
            listOf(Origin.Global(Source.USDA, "1"), Origin.Global(Source.USDA, "2"))
        stored.all { (food, at) -> food.facts == stew && at == loadedAt } shouldBe true
    }
}
