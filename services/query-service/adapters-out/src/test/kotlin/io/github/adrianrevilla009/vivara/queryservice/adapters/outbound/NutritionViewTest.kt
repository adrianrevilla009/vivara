package io.github.adrianrevilla009.vivara.queryservice.adapters.outbound

import io.github.adrianrevilla009.vivara.platform.kernel.context.Actor
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.testing.containers.TestPostgres
import io.github.adrianrevilla009.vivara.queryservice.application.NutritionView
import io.github.adrianrevilla009.vivara.queryservice.application.Trail
import io.github.adrianrevilla009.vivara.queryservice.application.Work
import io.github.adrianrevilla009.vivara.queryservice.domain.DiaryDay
import io.github.adrianrevilla009.vivara.queryservice.domain.NutrientKey
import io.github.adrianrevilla009.vivara.queryservice.domain.Nutrients
import io.github.adrianrevilla009.vivara.queryservice.domain.Period
import io.github.adrianrevilla009.vivara.queryservice.domain.Target
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.autoconfigure.EnableAutoConfiguration
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.context.annotation.ComponentScan
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import java.math.BigDecimal
import java.time.LocalDate

@SpringBootTest(
    classes = [NutritionViewTest.App::class],
    properties = [
        "spring.flyway.locations=classpath:db/platform,classpath:db/migration",
        "spring.main.web-application-type=none",
    ],
)
class NutritionViewTest
    @Autowired
    constructor(
        private val work: Work,
        private val view: NutritionView,
        private val trail: Trail,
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

        private fun energy(amount: String) = Nutrients(mapOf(NutrientKey("energyKcal") to BigDecimal(amount)))

        private fun day(
            plus: Long,
            revision: Long,
            amount: String,
        ) = DiaryDay(
            monday.plusDays(plus),
            revision,
            2,
            energy(amount),
            setOf(NutrientKey("ironMg"), NutrientKey("fatG")),
        )

        private fun target(
            plus: Long,
            revision: Long,
            amount: String?,
        ) = Target(monday.plusDays(plus), revision, amount?.let(::energy))

        private fun <T : Any> mine(work: () -> T) = this.work.run(gym, ana, work)

        private fun week(from: Long = 0) = Period(monday.plusDays(from), monday.plusDays(from + 6))

        @Test
        fun `events out of order or twice leave the newest day`() {
            listOf(day(0, 2, "200.5"), day(0, 1, "100"), day(0, 2, "200.5"), day(1, 1, "50"), day(7, 1, "1"))
                .forEach { mine { view.save(it) } }
            mine { view.daysIn(week()) } shouldContainExactly listOf(day(0, 2, "200.5"), day(1, 1, "50"))

            mine { view.save(day(0, 3, "300")) }
            mine { view.daysIn(Period(monday, monday)) } shouldContainExactly listOf(day(0, 3, "300"))
        }

        @Test
        fun `the targets of a period begin with the one that already held`() {
            listOf(target(-20, 1, "1500"), target(-10, 1, "1600"), target(3, 1, "1700"), target(9, 1, "1800"))
                .forEach { mine { view.save(it) } }
            mine { view.targetsIn(week()) }.map { it.from } shouldContainExactly
                listOf(monday.minusDays(10), monday.plusDays(3))
            mine { view.targetsIn(week(-30)) }.map { it.from } shouldContainExactly emptyList()

            // Removed, and the old event comes again.
            mine { view.save(target(-10, 2, null)) }
            mine { view.save(target(-10, 1, "1600")) }
            mine { view.targetsIn(week()) } shouldContainExactly listOf(target(-20, 1, "1500"), target(3, 1, "1700"))
        }

        @Test
        fun `nobody sees the days of others, not even in the same tenant`() {
            mine {
                view.save(day(0, 1, "100"))
                view.save(target(0, 1, "1500"))
            }

            listOf(gym to ActorId.new(), TenantId.new() to ana).forEach { (tenant, person) ->
                work.run(tenant, person) {
                    view.daysIn(week()).shouldBeEmpty()
                    view.targetsIn(week()).shouldBeEmpty()
                }
            }
            listOf("nutrition_day", "nutrition_target").forEach {
                jdbc.queryForObject("SELECT count(*) FROM $it", Int::class.java) shouldBe 0
            }
        }

        @Test
        fun `a read is told to the audit log`() {
            // The outbox deletes a row at once, so a trigger keeps what passed through.
            jdbc.execute(
                """
                CREATE TABLE passed (aggregatetype text, aggregateid text);
                CREATE FUNCTION keep() RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN
                  INSERT INTO passed VALUES (NEW.aggregatetype, NEW.aggregateid); RETURN NEW; END $$;
                CREATE TRIGGER keep BEFORE INSERT ON outbox FOR EACH ROW EXECUTE FUNCTION keep();
                """.trimIndent(),
            )

            mine { trail.read(gym, Actor.User(ana), ana) }

            jdbc.queryForList("SELECT * FROM passed") shouldBe
                listOf(mapOf("aggregatetype" to "audit.entry.v1", "aggregateid" to "$ana"))
        }

        companion object {
            @JvmStatic
            @DynamicPropertySource
            fun properties(registry: DynamicPropertyRegistry) =
                TestPostgres.register { name, value -> registry.add(name, value) }
        }
    }
