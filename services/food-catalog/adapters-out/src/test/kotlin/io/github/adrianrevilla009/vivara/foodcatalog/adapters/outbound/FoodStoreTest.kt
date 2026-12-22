package io.github.adrianrevilla009.vivara.foodcatalog.adapters.outbound

import io.github.adrianrevilla009.vivara.foodcatalog.application.Foods
import io.github.adrianrevilla009.vivara.foodcatalog.application.GlobalFoods
import io.github.adrianrevilla009.vivara.foodcatalog.application.OwnFoods
import io.github.adrianrevilla009.vivara.foodcatalog.application.SearchText
import io.github.adrianrevilla009.vivara.foodcatalog.application.Trail
import io.github.adrianrevilla009.vivara.foodcatalog.application.Work
import io.github.adrianrevilla009.vivara.foodcatalog.domain.Barcode
import io.github.adrianrevilla009.vivara.foodcatalog.domain.Basis
import io.github.adrianrevilla009.vivara.foodcatalog.domain.Food
import io.github.adrianrevilla009.vivara.foodcatalog.domain.FoodFacts
import io.github.adrianrevilla009.vivara.foodcatalog.domain.FoodId
import io.github.adrianrevilla009.vivara.foodcatalog.domain.Label
import io.github.adrianrevilla009.vivara.foodcatalog.domain.Nutrient
import io.github.adrianrevilla009.vivara.foodcatalog.domain.Nutrition
import io.github.adrianrevilla009.vivara.foodcatalog.domain.Origin
import io.github.adrianrevilla009.vivara.foodcatalog.domain.Serving
import io.github.adrianrevilla009.vivara.foodcatalog.domain.Source
import io.github.adrianrevilla009.vivara.platform.kernel.context.Actor
import io.github.adrianrevilla009.vivara.platform.kernel.getOrNull
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.kernel.id.UuidV7
import io.github.adrianrevilla009.vivara.platform.testing.containers.TestPostgres
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.autoconfigure.EnableAutoConfiguration
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.context.annotation.ComponentScan
import org.springframework.dao.DataAccessException
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import java.math.BigDecimal
import java.time.Instant

@SpringBootTest(
    classes = [FoodStoreTest.App::class],
    properties = ["spring.flyway.locations=classpath:db/platform,classpath:db/migration"],
)
class FoodStoreTest
    @Autowired
    constructor(
        private val work: Work,
        private val foods: Foods,
        private val own: OwnFoods,
        private val global: GlobalFoods,
        private val trail: Trail,
        private val jdbc: JdbcTemplate,
    ) {
        @EnableAutoConfiguration
        @ComponentScan
        class App

        private val gym = TenantId.new()
        private val ana = ActorId.new()
        private val ben = ActorId.new()

        private fun facts(
            name: String,
            brand: String? = null,
            barcode: String? = null,
        ) = FoodFacts(
            name = Label.of(name)!!,
            brand = brand?.let(Label::of),
            barcode = barcode?.let(Barcode::of),
            nutrition = Nutrition.per100(mapOf(Nutrient.ENERGY to BigDecimal("89.5"))).getOrNull()!!,
        )

        private fun addOwn(
            facts: FoodFacts,
            shared: Boolean = false,
        ) = Food(FoodId(UuidV7.generate()), facts, Origin.Own(gym, ana, shared)).also {
            work.run(gym, ana) { own.add(it) }
        }

        private fun addGlobal(
            name: String,
            other: String? = null,
            brand: String? = null,
            barcode: String? = null,
        ) = work.run(TenantId.PLATFORM, ActorId.new()) {
            jdbc.update(INSERT, TenantId.PLATFORM.value, "$name$brand", name, other, brand, barcode)
        }

        private fun search(
            text: String,
            person: ActorId = ana,
            tenant: TenantId = gym,
            limit: Int = 10,
        ) = work.run(tenant, person) { foods.search(SearchText.of(text)!!, limit) }.map { it.facts.name.value }

        @AfterEach
        fun clear() {
            jdbc.execute("TRUNCATE global_food, own_food")
        }

        @ParameterizedTest
        @CsvSource(
            "platano, Plátano",
            "PLÁTANOS, Plátano",
            "banana, Plátano",
            "bananas raw, Plátano",
            "pan mol, Pan de molde",
            "pan de molde, Pan de molde",
            "breads, 'Bread, white'",
            "white bre, 'Bread, white'",
            "mantequila, Mantequilla",
            "bananna, Plátano",
            "hacendado pan, Pan de molde",
            "yogurt with fruit, 'Yogurt, fruit'",
        )
        fun `foods are found in both languages, without accents, unfinished and misspelled`(
            text: String,
            name: String,
        ) {
            addGlobal("Plátano", other = "Bananas, raw")
            addGlobal("Pan de molde", brand = "Hacendado")
            addGlobal("Bread, white")
            addGlobal("Mantequilla")
            addGlobal("Yogurt, fruit")

            search(text) shouldContainExactly listOf(name)
        }

        @Test
        fun `the closest name comes first, then plain foods, then brands, each once`() {
            listOf("Chicken soup with rice", "Rice, white, cooked", "Rice").forEach { addGlobal(it) }
            addGlobal("Rice", brand = "Acme")
            addGlobal("Rice cakes", brand = "Acme")
            jdbc.queryForObject("SELECT count(*) FROM global_food", Int::class.java) shouldBe 5

            search("rice") shouldContainExactly
                listOf("Rice", "Rice", "Rice, white, cooked", "Rice cakes", "Chicken soup with rice")
        }

        @Test
        fun `the best foods are the same whatever their number`() {
            listOf("Chicken with rice", "Rice pudding", "Rice", "Rice cakes").forEach { addGlobal(it) }
            addOwn(facts("Rice at home"))
            val all = listOf("Rice", "Rice cakes", "Rice at home", "Rice pudding", "Chicken with rice")

            (1..all.size).forEach { limit -> search("rice", limit = limit) shouldContainExactly all.take(limit) }
        }

        @Test
        fun `own foods compete with global ones, and none of them is hidden`() {
            listOf("Rice", "Rice cakes").forEach { addGlobal(it) }
            addOwn(facts("Chicken with rice"))
            addOwn(facts("Rice"))
            addOwn(facts("Rice"), shared = true)

            search("rice") shouldContainExactly listOf("Rice", "Rice", "Rice", "Rice cakes", "Chicken with rice")
            work.run(gym, ana) { own.count(ana) } shouldBe 3
            work.run(gym, ben) { own.count(ben) } shouldBe 0
        }

        @Test
        fun `words that say nothing find nothing, and quotes are only text`() {
            addGlobal("Pan de molde")

            search("de la").shouldBeEmpty()
            search("o'brien & | ! :*").shouldBeEmpty()
        }

        @Test
        fun `every detail of a food survives`() {
            val food =
                addOwn(
                    FoodFacts(
                        name = Label.of("Gazpacho")!!,
                        otherName = Label.of("Cold tomato soup"),
                        brand = Label.of("Casa"),
                        barcode = Barcode.of("8480000109262"),
                        basis = Basis.ML,
                        nutrition =
                            Nutrition
                                .per100(
                                    mapOf(
                                        Nutrient.ENERGY to BigDecimal("44.123"),
                                        Nutrient.SALT to BigDecimal("0.6"),
                                    ),
                                ).getOrNull()!!,
                        servings = listOf(Serving.of(Label.of("glass")!!, BigDecimal("200.5"))!!),
                    ),
                )

            work.run(gym, ana) { foods.find(food.id)!! } shouldBe food
            work.run(gym, ana) { foods.withBarcode(food.facts.barcode!!)!! } shouldBe food
        }

        @Test
        fun `an own food comes before the global one with the same barcode`() {
            addGlobal("Cola", barcode = "08480000109262")
            val code = Barcode.of("8480000109262")!!
            work.run(gym, ana) { foods.withBarcode(code)!! }.origin shouldBe Origin.Global(Source.USDA, "Colanull")
            addOwn(facts("My cola", barcode = "8480000109262"))
            addOwn(facts("House cola", barcode = "8480000109262"), shared = true)

            work
                .run(gym, ana) { foods.withBarcode(code)!! }
                .facts.name.value shouldBe "My cola"
            work
                .run(gym, ben) { foods.withBarcode(code)!! }
                .facts.name.value shouldBe "House cola"
        }

        @Test
        fun `own foods are seen by their person, shared ones by their tenant`() {
            val secret = addOwn(facts("Secret stew"))
            val shared = addOwn(facts("House stew"), shared = true)

            search("stew") shouldContainExactly listOf("House stew", "Secret stew")
            search("stew", person = ben) shouldContainExactly listOf("House stew")
            search("stew", tenant = TenantId.new()).shouldBeEmpty()
            work.run(gym, ben) {
                (foods.find(secret.id) == null) shouldBe true
                own.remove(secret.id)
                jdbc.queryForList("SELECT 1 FROM own_food", Int::class.java) shouldContainExactly listOf(1)
            }
            jdbc.queryForList("SELECT 1 FROM own_food").shouldBeEmpty()
            work.run(gym, ana) { own.remove(shared.id) }
            search("stew") shouldContainExactly listOf("Secret stew")
        }

        @Test
        fun `nobody but the platform writes global foods, and nobody writes for another`() {
            addGlobal("Rice")

            shouldThrow<DataAccessException> {
                work.run(gym, ana) { jdbc.update(INSERT, gym.value, "x", "x", null, null, null) }
            }
            shouldThrow<DataAccessException> {
                work.run(gym, ana) { jdbc.update(INSERT, TenantId.PLATFORM.value, "x", "x", null, null, null) }
            }
            work.run(gym, ana) { jdbc.update("UPDATE global_food SET name = 'x'") } shouldBe 0
            work.run(gym, ana) { jdbc.update("DELETE FROM global_food") } shouldBe 0
            shouldThrow<DataAccessException> {
                work.run(gym, ben) { own.add(Food(FoodId(UuidV7.generate()), facts("x"), Origin.Own(gym, ana, false))) }
            }
            shouldThrow<IllegalArgumentException> {
                own.add(Food(FoodId(UuidV7.generate()), facts("x"), Origin.Global(Source.USDA, "1")))
            }
        }

        private fun put(
            loadedAt: String,
            vararg foods: Pair<String, FoodFacts>,
        ) = work.asPlatform {
            global.put(
                foods.map { (id, facts) -> Food(FoodId(UuidV7.generate()), facts, Origin.Global(Source.USDA, id)) },
                Instant.parse(loadedAt),
            )
        }

        @Test
        fun `a load in between changes nothing when the newest said the same as the oldest`() {
            put("2026-03-01T00:00:00Z", "1" to facts("Rice"))
            put("2026-05-01T00:00:00Z", "1" to facts("Rice"))
            put("2026-04-01T00:00:00Z", "1" to facts("Typing error")) shouldBe 0

            search("rice") shouldContainExactly listOf("Rice")
        }

        @Test
        fun `a newer load replaces a food, the same or an older one writes nothing`() {
            val march = "2026-03-01T00:00:00Z"
            put(march, "1" to facts("Rice"), "2" to facts("Beans")) shouldBe 2
            val id = work.run(gym, ana) { foods.search(SearchText.of("rice")!!, 1).single() }.id

            put(march, "1" to facts("Rice again")) shouldBe 0
            put("2026-02-01T00:00:00Z", "1" to facts("Old rice")) shouldBe 0
            search("rice") shouldContainExactly listOf("Rice")
            put("2026-04-01T00:00:00Z", "1" to facts("New rice"), "3" to facts("Oats")) shouldBe 2

            search("rice") shouldContainExactly listOf("New rice")
            work
                .run(gym, ana) { foods.find(id)!! }
                .facts.name.value shouldBe "New rice"
        }

        @Test
        fun `only the platform loads foods`() {
            val food = Food(FoodId(UuidV7.generate()), facts("x"), Origin.Global(Source.USDA, "1"))

            shouldThrow<DataAccessException> { work.run(gym, ana) { global.put(listOf(food), Instant.EPOCH) } }
            shouldThrow<IllegalArgumentException> {
                global.put(listOf(food.copy(origin = Origin.Own(gym, ana, true))), Instant.EPOCH)
            }
        }

        @Test
        fun `the search index is used although the table has row-level security`() {
            val plan =
                work.run(gym, ana) {
                    jdbc.execute("SET LOCAL enable_seqscan = off")
                    jdbc.queryForList(
                        "EXPLAIN SELECT id FROM global_food WHERE words @@ food_query(ARRAY['rice'])",
                        String::class.java,
                    )
                }

            plan.joinToString("\n") shouldContain "global_food_words"
        }

        @Test
        fun `sharing leaves an audit entry in the transaction`() {
            // The outbox deletes a row at once, so a trigger keeps what passed through.
            jdbc.execute(
                """
                CREATE TABLE passed (aggregatetype text, aggregateid text);
                CREATE FUNCTION keep() RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN
                  INSERT INTO passed VALUES (NEW.aggregatetype, NEW.aggregateid); RETURN NEW; END $$;
                CREATE TRIGGER keep BEFORE INSERT ON outbox FOR EACH ROW EXECUTE FUNCTION keep();
                """.trimIndent(),
            )
            val food = addOwn(facts("Stew"), shared = true)

            work.run(gym, ana) { trail.record(gym, Actor.User(ana), "food.shared", food.id) }

            jdbc.queryForList("SELECT aggregatetype || ' ' || aggregateid FROM passed", String::class.java) shouldBe
                listOf("audit.entry.v1 ${food.id}")
        }

        companion object {
            private const val INSERT =
                "INSERT INTO global_food (id, tenant_id, source, source_id, name, other_name, brand, barcode, basis, " +
                    "nutrition, servings, loaded_at) VALUES (gen_random_uuid(), ?, 'USDA', ?, ?, ?, ?, ?, 'G', " +
                    "'{\"energyKcal\":\"100\"}', '[]', now())"

            @JvmStatic
            @DynamicPropertySource
            fun properties(registry: DynamicPropertyRegistry) =
                TestPostgres.register { name, value -> registry.add(name, value) }
        }
    }
