package io.github.adrianrevilla009.vivara.nutrition.adapters.outbound

import io.github.adrianrevilla009.vivara.nutrition.application.CommandLog
import io.github.adrianrevilla009.vivara.nutrition.application.Consents
import io.github.adrianrevilla009.vivara.nutrition.application.DayChanged
import io.github.adrianrevilla009.vivara.nutrition.application.Diary
import io.github.adrianrevilla009.vivara.nutrition.application.DiaryEvents
import io.github.adrianrevilla009.vivara.nutrition.application.Recipes
import io.github.adrianrevilla009.vivara.nutrition.application.Refusal
import io.github.adrianrevilla009.vivara.nutrition.application.TargetChanged
import io.github.adrianrevilla009.vivara.nutrition.application.TargetEvents
import io.github.adrianrevilla009.vivara.nutrition.application.Targets
import io.github.adrianrevilla009.vivara.nutrition.application.Trail
import io.github.adrianrevilla009.vivara.nutrition.application.Work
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
import io.github.adrianrevilla009.vivara.nutrition.domain.Totals
import io.github.adrianrevilla009.vivara.platform.idempotency.Fingerprint
import io.github.adrianrevilla009.vivara.platform.idempotency.IdempotencyKey
import io.github.adrianrevilla009.vivara.platform.kernel.Outcome
import io.github.adrianrevilla009.vivara.platform.kernel.context.Actor
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.kernel.id.UuidV7
import io.github.adrianrevilla009.vivara.platform.messaging.AvroEventCodec
import io.github.adrianrevilla009.vivara.platform.testing.containers.TestPostgres
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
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
import java.time.LocalDate
import java.util.Optional
import java.util.concurrent.Executors

@SpringBootTest(
    classes = [DiaryStoreTest.App::class],
    properties = [
        "spring.flyway.locations=classpath:db/platform,classpath:db/migration",
        "vivara.food-catalog.url=http://localhost:1",
        "spring.main.web-application-type=none",
    ],
)
@Suppress("LongParameterList") // one per port under test
class DiaryStoreTest
    @Autowired
    constructor(
        private val work: Work,
        private val log: CommandLog,
        private val diary: Diary,
        private val consents: Consents,
        private val events: DiaryEvents,
        private val trail: Trail,
        private val targets: Targets,
        private val targetEvents: TargetEvents,
        private val recipes: Recipes,
        private val jdbc: JdbcTemplate,
    ) {
        @EnableAutoConfiguration(
            excludeName = ["io.github.adrianrevilla009.vivara.platform.security.SecurityAutoConfiguration"],
        )
        @ComponentScan
        class App

        private val gym = TenantId.new()
        private val ana = ActorId.new()
        private val monday = LocalDate.of(2026, 11, 30)
        private val at = Instant.parse("2026-11-30T23:30:00.123Z")
        private val milk =
            Content.Food(
                FoodId(UuidV7.generate()),
                "Milk",
                "Casa",
                Quantity.of(BigDecimal("200.125"))!!,
                Measure.ML,
                Nutrients(
                    mapOf(NutrientKey.ENERGY to BigDecimal("61.5"), NutrientKey("calciumMg") to BigDecimal("113")),
                ),
            )
        private val pizza = Content.Quick.of(null, mapOf(NutrientKey.ENERGY to BigDecimal("800")))!!

        private fun entry(
            content: Content = milk,
            date: LocalDate = monday,
        ) = Entry(EntryId(UuidV7.generate()), date, Meal.LUNCH, content, at)

        private fun <T : Any> mine(work: () -> T) = this.work.run(gym, ana, work)

        private fun add(vararg entries: Entry) =
            mine {
                entries.map { it.date }.distinct().forEach(diary::open)
                diary.add(entries.toList())
            }

        @Test
        fun `entries come back as they were, in their day`() {
            val toast =
                Content.Dish(
                    RecipeId(UuidV7.generate()),
                    "Toast",
                    Quantity.of(BigDecimal("1.5"))!!,
                    milk.perBase,
                )
            val entries = listOf(entry(), entry(pizza), entry(toast))
            add(*entries.toTypedArray(), entry(date = monday.plusDays(1)))

            mine { diary.on(monday) } shouldContainExactly entries
            mine { diary.find(entries[1].id)!! } shouldBe entries[1]
        }

        @Test
        fun `an entry is changed and removed`() {
            val (food, quick) = listOf(entry(), entry(pizza))
            add(food, quick)
            val more = food.copy(meal = Meal.DINNER, content = milk.copy(quantity = Quantity.of(BigDecimal("300"))!!))
            val named =
                quick.copy(content = Content.Quick.of("Pizza", mapOf(NutrientKey.ENERGY to BigDecimal("900")))!!)
            mine {
                diary.replace(more)
                diary.replace(named)
            }
            mine { diary.on(monday) } shouldContainExactly listOf(more, named)

            mine { diary.remove(food.id) }
            mine { diary.on(monday) } shouldContainExactly listOf(named)
        }

        @Test
        fun `nobody else sees or changes an entry, not even in the same tenant`() {
            val secret = entry()
            add(secret)

            listOf(gym to ActorId.new(), TenantId.new() to ana).forEach { (tenant, person) ->
                work.run(tenant, person) {
                    diary.on(monday).shouldBeEmpty()
                    listOfNotNull(diary.find(secret.id)).shouldBeEmpty()
                    diary.replace(secret.copy(meal = Meal.SNACK))
                    diary.remove(secret.id)
                }
            }
            listOf("diary_entry", "diary_day").forEach {
                jdbc.queryForObject("SELECT count(*) FROM $it", Int::class.java) shouldBe 0
            }
            shouldThrow<DataAccessException> {
                work.run(gym, ActorId.new()) {
                    jdbc.update("INSERT INTO diary_day VALUES (?, ?, now(), 1)", gym.value, ana.value)
                }
            }
            mine { diary.on(monday) } shouldContainExactly listOf(secret)
        }

        @Test
        fun `changes of one day wait for each other, so no revision comes twice`() {
            val revisions =
                Executors.newFixedThreadPool(4).use { pool ->
                    List(12) {
                        pool.submit<Pair<Long, Int>> {
                            mine {
                                val revision = diary.open(monday)
                                diary.add(listOf(entry(pizza)))
                                revision to diary.on(monday).size
                            }
                        }
                    }.map { it.get() }
                }

            revisions shouldContainExactlyInAnyOrder (1..12).map { it.toLong() to it }
        }

        @Test
        fun `the newest answer about health data counts, in every tenant`() {
            fun record(
                version: Int?,
                seconds: Long,
            ) = work.asPerson(ana) { consents.record(ana, version, at.plusSeconds(seconds)) }

            fun agreed(
                tenant: TenantId,
                person: ActorId,
            ) = work.run(tenant, person) { Optional.ofNullable(consents.agreedTo()) }.orElse(null)

            agreed(gym, ana) shouldBe null
            record(2, 10)
            agreed(gym, ana) shouldBe 2
            agreed(TenantId.new(), ana) shouldBe 2
            agreed(gym, ActorId.new()) shouldBe null

            record(null, 20)
            record(2, 10)
            agreed(gym, ana) shouldBe null
        }

        @Test
        fun `a person cannot write a consent inside a tenant`() {
            shouldThrow<DataAccessException> { mine { consents.record(ana, 1, at) } }
        }

        @Test
        fun `a changed day is one event in the shape of the contract`() {
            // The outbox deletes a row at once, so a trigger keeps what passed through.
            jdbc.execute(
                """
                CREATE TABLE passed (aggregatetype text, aggregateid text, payload bytea);
                CREATE FUNCTION keep() RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN
                  INSERT INTO passed VALUES (NEW.aggregatetype, NEW.aggregateid, NEW.payload); RETURN NEW; END $$;
                CREATE TRIGGER keep BEFORE INSERT ON outbox FOR EACH ROW EXECUTE FUNCTION keep();
                """.trimIndent(),
            )
            val totals = Totals.of(listOf(entry(), entry(pizza)))
            mine { events.changed(DayChanged(gym, ana, monday, 7, 2, totals, at)) }

            mine {
                targetEvents.changed(TargetChanged(gym, ana, monday, goal("2000"), 3, at))
                targetEvents.changed(TargetChanged(gym, ana, monday, null, 4, at))
            }
            val codec = AvroEventCodec.load("events/target-changed/v1")
            jdbc
                .queryForList("SELECT * FROM passed WHERE aggregatetype = 'nutrition.target.v1'")
                .map { codec.decode(it["payload"] as ByteArray) to it["aggregateid"] }
                .map { (event, key) ->
                    "$key ${event["validFrom"]} ${event["revision"]} ${(event["nutrients"] as Map<*, *>?)?.toSortedMap(
                        compareBy { "$it" },
                    )}"
                } shouldBe
                listOf(
                    "$ana 2026-11-30 3 {carbohydrateG=50.5, energyKcal=2000, fatG=50.5, proteinG=50.5}",
                    "$ana 2026-11-30 4 null",
                )

            mine { trail.read(gym, Actor.User(ana), ana) }

            val row = jdbc.queryForMap("SELECT * FROM passed WHERE aggregatetype = 'nutrition.diary.v1'")
            jdbc.queryForList("SELECT aggregateid FROM passed WHERE aggregatetype = 'audit.entry.v1'") shouldBe
                listOf(mapOf("aggregateid" to "$ana"))
            val event = AvroEventCodec.load("events/diary-day-changed/v1").decode(row["payload"] as ByteArray)
            row["aggregateid"] shouldBe "$ana"
            listOf(
                "personId",
                "date",
                "revision",
                "entries",
                "incomplete",
                "occurredAt",
            ).map { "${event[it]}" } shouldBe
                listOf("$ana", "2026-11-30", "7", "2", "[calciumMg]", "${at.toEpochMilli()}")
            (event["totals"] as Map<*, *>).map { (key, amount) -> "$key $amount" }.toSet() shouldBe
                setOf("energyKcal 923.077", "calciumMg 226.141")
        }

        private fun goal(energy: String) =
            DailyGoal.of(
                mapOf(NutrientKey.ENERGY to BigDecimal(energy)) +
                    listOf(NutrientKey.PROTEIN, NutrientKey.CARBOHYDRATE, NutrientKey.FAT)
                        .associateWith { BigDecimal("50.5") },
            )!!

        @Test
        fun `the target that began last holds, for its person only`() {
            fun energyOn(
                days: Long,
                person: ActorId = ana,
            ) = work
                .run(gym, person) { Optional.ofNullable(targets.on(monday.plusDays(days))) }
                .map { "${it.from} ${it.goal.nutrients[NutrientKey.ENERGY]}" }
                .orElse(null)

            mine { targets.put(monday, goal("2000"))!! } shouldBe 1
            mine { targets.put(monday.plusDays(7), goal("1800"))!! } shouldBe 1
            mine { targets.put(monday.plusDays(7), goal("1900"))!! } shouldBe 2

            listOf(-1L, 6, 7).map { energyOn(it) } shouldBe listOf(null, "2026-11-30 2000", "2026-12-07 1900")
            energyOn(7, ActorId.new()) shouldBe null

            mine { targets.put(monday.plusDays(7), null)!! } shouldBe 3
            mine { Optional.ofNullable(targets.put(monday.plusDays(7), null)) }.isPresent shouldBe false
            energyOn(7) shouldBe "2026-11-30 2000"
            mine { targets.put(monday.plusDays(7), goal("1700"))!! } shouldBe 4
        }

        @Test
        fun `a recipe is seen by its author, or by the tenant when shared`() {
            fun recipe(
                name: String,
                shared: Boolean,
            ) = Recipe(
                RecipeId(UuidV7.generate()),
                RecipeName.of(name)!!,
                Quantity.of(BigDecimal("2.5"))!!,
                listOf(milk, milk.copy(brand = null)),
                ana,
                shared,
            )
            val secret = recipe("Secret", shared = false)
            Thread.sleep(2) // ids of one millisecond have no order
            val open = recipe("Open", shared = true)
            mine { listOf(secret, open).forEach(recipes::add) }

            fun seenBy(
                tenant: TenantId,
                person: ActorId,
            ) = work.run(tenant, person) { recipes.newest(null, 10) }

            seenBy(gym, ana) shouldContainExactly listOf(open, secret)
            seenBy(gym, ActorId.new()) shouldContainExactly listOf(open)
            seenBy(TenantId.new(), ana).shouldBeEmpty()
            mine { recipes.newest(open.id, 10) } shouldContainExactly listOf(secret)
            mine { recipes.newest(null, 1) } shouldContainExactly listOf(open)
            mine { recipes.count(ana) } shouldBe 2
            shouldThrow<DataAccessException> {
                work.run(gym, ActorId.new()) { recipes.add(recipe("Forged", shared = true)) }
            }

            work.run(gym, ActorId.new()) {
                recipes.remove(secret.id)
                listOfNotNull(recipes.find(secret.id)).shouldBeEmpty()
                recipes.find(open.id)!! shouldBe open
                jdbc.update("UPDATE recipe SET author_id = current_setting('app.person_id')::uuid") shouldBe 0
            }
            mine { recipes.find(secret.id)!! } shouldBe secret
            mine { recipes.remove(secret.id) }
            seenBy(gym, ana) shouldContainExactly listOf(open)
        }

        @Test
        fun `a key works once`() {
            fun once(command: String) =
                mine {
                    log.once(gym, IdempotencyKey("attempt-1"), Fingerprint.of(Actor.User(ana), command)) {
                        Outcome.success(command)
                    }
                }

            once("a") shouldBe Outcome.success("a")
            once("a") shouldBe Outcome.success("a")
            once("b") shouldBe Outcome.failure(Refusal.KEY_REUSED)
        }

        companion object {
            @JvmStatic
            @DynamicPropertySource
            fun properties(registry: DynamicPropertyRegistry) =
                TestPostgres.register { name, value -> registry.add(name, value) }
        }
    }
