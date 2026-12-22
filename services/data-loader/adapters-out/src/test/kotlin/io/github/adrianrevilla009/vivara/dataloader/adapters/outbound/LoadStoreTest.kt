package io.github.adrianrevilla009.vivara.dataloader.adapters.outbound

import io.github.adrianrevilla009.vivara.dataloader.application.CommandLog
import io.github.adrianrevilla009.vivara.dataloader.application.FoodEvents
import io.github.adrianrevilla009.vivara.dataloader.application.Quarantine
import io.github.adrianrevilla009.vivara.dataloader.application.Refusal
import io.github.adrianrevilla009.vivara.dataloader.application.Runs
import io.github.adrianrevilla009.vivara.dataloader.application.Staging
import io.github.adrianrevilla009.vivara.dataloader.application.Trail
import io.github.adrianrevilla009.vivara.dataloader.application.Work
import io.github.adrianrevilla009.vivara.dataloader.domain.Basis
import io.github.adrianrevilla009.vivara.dataloader.domain.Defect
import io.github.adrianrevilla009.vivara.dataloader.domain.LoadedFood
import io.github.adrianrevilla009.vivara.dataloader.domain.NutrientKey
import io.github.adrianrevilla009.vivara.dataloader.domain.Portion
import io.github.adrianrevilla009.vivara.dataloader.domain.Rejected
import io.github.adrianrevilla009.vivara.dataloader.domain.Run
import io.github.adrianrevilla009.vivara.dataloader.domain.RunId
import io.github.adrianrevilla009.vivara.dataloader.domain.RunState
import io.github.adrianrevilla009.vivara.dataloader.domain.Source
import io.github.adrianrevilla009.vivara.dataloader.domain.SourceRecord
import io.github.adrianrevilla009.vivara.dataloader.domain.Tally
import io.github.adrianrevilla009.vivara.platform.idempotency.IdempotencyKey
import io.github.adrianrevilla009.vivara.platform.kernel.Outcome
import io.github.adrianrevilla009.vivara.platform.kernel.context.Actor
import io.github.adrianrevilla009.vivara.platform.kernel.getOrNull
import io.github.adrianrevilla009.vivara.platform.kernel.id.UuidV7
import io.github.adrianrevilla009.vivara.platform.messaging.AvroEventCodec
import io.github.adrianrevilla009.vivara.platform.testing.containers.TestPostgres
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import org.apache.avro.generic.GenericRecord
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.autoconfigure.EnableAutoConfiguration
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.context.annotation.ComponentScan
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import java.math.BigDecimal
import java.time.Instant

@SpringBootTest(
    classes = [LoadStoreTest.App::class],
    properties = ["spring.flyway.locations=classpath:db/platform,classpath:db/migration"],
)
@Suppress("LongParameterList") // one per port under test
class LoadStoreTest
    @Autowired
    constructor(
        private val work: Work,
        private val runs: Runs,
        private val staging: Staging,
        private val quarantine: Quarantine,
        private val events: FoodEvents,
        private val trail: Trail,
        private val log: CommandLog,
        private val jdbc: JdbcTemplate,
    ) {
        @EnableAutoConfiguration
        @ComponentScan
        class App

        private val start = Instant.parse("2026-12-01T03:00:00Z")

        @BeforeEach
        fun empty() {
            work.run { listOf("run", "staged_food").forEach { jdbc.update("DELETE FROM $it") } }
            // The outbox deletes a row at once, so a trigger keeps what passed through.
            jdbc.execute(
                """
                DROP TABLE IF EXISTS passed;
                CREATE TABLE passed (aggregatetype text, payload bytea);
                CREATE OR REPLACE FUNCTION keep() RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN
                  INSERT INTO passed VALUES (NEW.aggregatetype, NEW.payload); RETURN NEW; END $$;
                CREATE OR REPLACE TRIGGER keep BEFORE INSERT ON outbox FOR EACH ROW EXECUTE FUNCTION keep();
                """.trimIndent(),
            )
        }

        private fun run(
            source: Source = Source.USDA,
            at: Instant = start,
        ) = Run(RunId(UuidV7.generate()), source, RunState.RUNNING, at)

        private fun food(
            id: String,
            name: String = "Food $id",
            edition: Long = 1,
        ) = LoadedFood
            .of(
                SourceRecord(
                    id,
                    edition,
                    name,
                    otherName = "Otra",
                    barcode = "8480000109262",
                    basis = Basis.ML,
                    nutrition = mapOf(NutrientKey.ENERGY to BigDecimal("100"), NutrientKey.FAT to BigDecimal("0.5")),
                    portions = listOf(Portion("1 cup", BigDecimal("240"))),
                ),
            ).getOrNull()!!

        private fun put(vararg foods: LoadedFood) = work.run { staging.put(Source.USDA, foods.toList()) }

        private fun unsent() = work.run { staging.unsent(Source.USDA, 10) }

        @Test
        fun `one load per source runs at a time, and its tally is kept`() {
            val first = run()
            work.run { runs.start(first) } shouldBe true
            work.run { runs.start(run()) } shouldBe false
            work.run { runs.start(run(Source.OPEN_FOOD_FACTS)) } shouldBe true

            val later = start.plusSeconds(60)
            work.run { runs.progress(first.id, Tally(5, 2, 0), later) } shouldBe true
            work.run { runs.progress(first.id, Tally(1, 0, 3), later) } shouldBe true
            work.run { runs.finish(first.id, RunState.FAILED, later, "It broke") }

            work.run { runs.find(first.id)!! } shouldBe
                first.copy(state = RunState.FAILED, finishedAt = later, tally = Tally(6, 2, 3), failure = "It broke")
            work.run { runs.latest(1) }.single().source shouldBe Source.OPEN_FOOD_FACTS
            work.run { listOfNotNull(runs.find(RunId(UuidV7.generate()))) }.shouldBeEmpty()
            work.run { runs.start(run()) } shouldBe true
        }

        @Test
        fun `a load without a sign of life is given up, and can change nothing any more`() {
            val silent = run()
            val lively = run(Source.OPEN_FOOD_FACTS)
            work.run { runs.start(silent) && runs.start(lively) }
            work.run { runs.progress(lively.id, Tally(), start.plusSeconds(100)) }

            work.run { runs.interruptSilent(start.plusSeconds(50), start.plusSeconds(120)) }
            work.run { runs.progress(silent.id, Tally(1), start.plusSeconds(130)) } shouldBe false
            work.run { runs.finish(silent.id, RunState.COMPLETED, start.plusSeconds(130)) }

            work.run { runs.find(silent.id)!! } shouldBe
                silent.copy(state = RunState.INTERRUPTED, finishedAt = start.plusSeconds(120))
            work.run { runs.find(lively.id)!!.state } shouldBe RunState.RUNNING
        }

        @Test
        fun `foods come back as they were, until they were sent and again when they change`() {
            put(food("a"), food("b"))
            unsent() shouldContainExactly listOf(food("a"), food("b"))

            work.run { staging.markSent(Source.USDA, listOf(food("a"), food("b"))) }
            put(food("a", edition = 2), food("b", name = "Better", edition = 2), food("c"))

            unsent().map { it.name } shouldContainExactly listOf("Better", "Food c")
            work.run { staging.unsent(Source.OPEN_FOOD_FACTS, 10) }.shouldBeEmpty()
        }

        @Test
        fun `the highest edition stays, also within one batch`() {
            put(food("a", name = "New", edition = 9), food("a", name = "Old", edition = 3))
            put(food("a", name = "Older", edition = 1))
            unsent().single().name shouldBe "New"

            put(food("a", name = "Corrected", edition = 9))
            unsent().single().name shouldBe "Corrected"
        }

        @Test
        fun `the database knows how much was staged before it is asked for it`() {
            put(*Array(50) { food("$it") })
            work.run { staging.complete() }

            jdbc.queryForObject(
                "SELECT reltuples FROM pg_class WHERE relname = 'staged_food'",
                Int::class.java,
            ) shouldBe 50
        }

        @Test
        fun `rejected records are listed in pages`() {
            val run = run()
            val rejected = (1L..3L).map { Rejected(it, "id-$it", Defect.NO_ENERGY) }
            work.run {
                runs.start(run)
                quarantine.add(run.id, rejected)
            }

            work.run { quarantine.list(run.id, 0, 2) } shouldContainExactly rejected.take(2)
            work.run { quarantine.list(run.id, 2, 2) } shouldContainExactly rejected.drop(2)
        }

        @Test
        fun `a batch is one event in the shape of the contract`() {
            work.run { events.loaded(Source.USDA, start, listOf(food("a"), food("b"))) }

            val row = jdbc.queryForMap("SELECT * FROM passed")
            val event = AvroEventCodec.load("events/foods-loaded/v1").decode(row["payload"] as ByteArray)
            row["aggregatetype"] shouldBe "data-loader.foods.v1"
            "${event["source"]}" shouldBe "USDA"
            val foods = (event["foods"] as List<*>).map { it as GenericRecord }
            foods.map { "${it["sourceId"]}" } shouldContainExactly listOf("a", "b")
            foods.first().let {
                listOf(
                    it["name"],
                    it["otherName"],
                    it["barcode"],
                    it["basis"],
                ).map(Any?::toString)
            } shouldBe
                listOf("Food a", "Otra", "08480000109262", "ML")
            (foods.first()["nutrition"] as Map<*, *>).map { (key, amount) -> "$key $amount" }.toSet() shouldBe
                setOf("energyKcal 100", "fatG 0.5")
            "${foods.first()["servings"]}" shouldBe """[{"label": "1 cup", "amount": "240"}]"""
        }

        @Test
        fun `a batch that fails half way was never sent`() {
            put(food("a"))

            shouldThrow<IllegalStateException> {
                work.run {
                    events.loaded(Source.USDA, start, listOf(food("a")))
                    staging.markSent(Source.USDA, listOf(food("a")))
                    error("The pod stops")
                }
            }

            unsent() shouldContainExactly listOf(food("a"))
            jdbc.queryForList("SELECT * FROM passed").shouldBeEmpty()
        }

        @Test
        fun `a start is audited, and its key works once`() {
            val key = IdempotencyKey("start-usda")
            var starts = 0

            fun start(source: Source) =
                work.run {
                    log.once(key, Actor.System, source) {
                        trail.started(Actor.System, run(source))
                        Outcome.success("${++starts}")
                    }
                }

            start(Source.USDA) shouldBe Outcome.success("1")
            start(Source.USDA) shouldBe Outcome.success("1")
            start(Source.OPEN_FOOD_FACTS) shouldBe Outcome.failure(Refusal.KEY_REUSED)
            jdbc.queryForList("SELECT aggregatetype FROM passed", String::class.java) shouldContainExactly
                listOf("audit.entry.v1")
        }

        @Test
        fun `nothing is visible outside the platform`() {
            put(food("a"))

            jdbc.queryForObject("SELECT count(*) FROM staged_food", Int::class.java) shouldBe 0
        }

        companion object {
            @JvmStatic
            @DynamicPropertySource
            fun database(registry: DynamicPropertyRegistry) =
                TestPostgres.register { name, value -> registry.add(name, value) }
        }
    }
