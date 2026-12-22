package io.github.adrianrevilla009.vivara.nutrition.adapters.inbound

import io.github.adrianrevilla009.vivara.nutrition.application.Day
import io.github.adrianrevilla009.vivara.nutrition.application.Draft
import io.github.adrianrevilla009.vivara.nutrition.application.Helping
import io.github.adrianrevilla009.vivara.nutrition.application.Intake
import io.github.adrianrevilla009.vivara.nutrition.application.KeepDiary
import io.github.adrianrevilla009.vivara.nutrition.application.KeepRecipes
import io.github.adrianrevilla009.vivara.nutrition.application.KeepTargets
import io.github.adrianrevilla009.vivara.nutrition.application.Refusal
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
import io.github.adrianrevilla009.vivara.nutrition.domain.Totals
import io.github.adrianrevilla009.vivara.platform.idempotency.IdempotencyKey
import io.github.adrianrevilla009.vivara.platform.kernel.Outcome
import io.github.adrianrevilla009.vivara.platform.kernel.context.Actor
import io.github.adrianrevilla009.vivara.platform.kernel.context.RequestContext
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.kernel.paging.Cursor
import io.github.adrianrevilla009.vivara.platform.kernel.paging.Page
import io.github.adrianrevilla009.vivara.platform.testing.security.TestTokenIssuer
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.mockk.clearAllMocks
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.autoconfigure.EnableAutoConfiguration
import org.springframework.boot.kafka.autoconfigure.KafkaAutoConfiguration
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.http.HttpMethod
import org.springframework.http.MediaType
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate

private const val ID = "0195d3a0-0000-7000-8000-000000000001"
private const val TARGET = "/v1/targets/2026-12-01"
private const val PROPOSALS = "/v1/target-proposals"
private const val GOAL = """{"energyKcal":1820,"proteinG":91,"carbohydrateG":228,"fatG":61}"""

/** Targets and recipes. */
@SpringBootTest(classes = [PlanControllersTest.App::class])
@AutoConfigureMockMvc
class PlanControllersTest
    @Autowired
    constructor(
        private val mvc: MockMvc,
        private val diary: KeepDiary,
        private val targets: KeepTargets,
        private val recipes: KeepRecipes,
    ) {
        @EnableAutoConfiguration(
            exclude = [KafkaAutoConfiguration::class],
            excludeName = ["io.github.adrianrevilla009.vivara.platform.messaging.MessagingAutoConfiguration"],
        )
        @Import(DiaryController::class, TargetController::class, RecipeController::class)
        class App {
            @Bean
            fun diary() = mockk<KeepDiary>()

            @Bean
            fun targets() = mockk<KeepTargets>()

            @Bean
            fun recipes() = mockk<KeepRecipes>()
        }

        private val tenant = TenantId.new()
        private val ana = ActorId.new()
        private val context = RequestContext(tenant, Actor.User(ana))
        private val date = LocalDate.parse("2026-12-01")
        private val goal =
            DailyGoal.of(
                mapOf(
                    NutrientKey.ENERGY to BigDecimal("1820"),
                    NutrientKey.PROTEIN to BigDecimal("91"),
                    NutrientKey.CARBOHYDRATE to BigDecimal("228"),
                    NutrientKey.FAT to BigDecimal("61"),
                ),
            )!!
        private val milk =
            Content.Food(
                FoodId.parse(ID),
                "Milk",
                null,
                quantity("200"),
                Measure.ML,
                Nutrients(mapOf(NutrientKey.ENERGY to BigDecimal("61.5"))),
            )
        private val shake =
            Recipe(RecipeId.parse(ID), RecipeName.of("Shake")!!, quantity("2"), listOf(milk), ActorId.new(), true)

        @BeforeEach
        fun reset() = clearAllMocks()

        private fun quantity(amount: String) = Quantity.of(BigDecimal(amount))!!

        private fun call(
            method: String,
            path: String,
            body: String? = null,
        ) = mvc
            .perform(
                request(HttpMethod.valueOf(method), path)
                    .header("Authorization", "Bearer ${issuer.token("$tenant", "$ana")}")
                    .header("Idempotency-Key", "attempt-1")
                    .apply { body?.let { contentType(MediaType.APPLICATION_JSON).content(it) } },
            ).andReturn()
            .response

        @Test
        fun `a target is set and removed`() {
            every { targets.set(context, Target(date, goal)) } returns Outcome.success(Unit)
            every { targets.remove(context, date) } returns Outcome.failure(Refusal.NOT_FOUND)

            call("PUT", TARGET, GOAL).status shouldBe 204
            call("PUT", TARGET, """{"energyKcal":1820}""").status shouldBe 422
            call("PUT", "/v1/targets/today", GOAL).status shouldBe 400
            call("DELETE", TARGET).let {
                it.status shouldBe 404
                it.contentAsString shouldContain "There is no such target"
            }
        }

        @Test
        fun `a day shows its target and eaten portions`() {
            val dish = Content.Dish(shake.id, "Shake", quantity("1.5"), shake.perPortion)
            val entries = listOf(Entry(EntryId.parse(ID), date, Meal.SNACK, dish, Instant.EPOCH))
            every { diary.day(context, date) } returns
                Day(date, entries, Totals.of(entries), Target(date.minusDays(1), goal), canLog = true)

            call("GET", "/v1/diary/2026-12-01").contentAsString.let {
                it shouldContain """"target":{"from":"2026-11-30","goal":$GOAL}"""
                it shouldContain
                    """"kind":"RECIPE","name":"Shake","brand":null,"foodId":null,"recipeId":"$ID","amount":1.5,""" +
                    """"measure":null,"nutrients":{"energyKcal":92.25}"""
            }
        }

        @Test
        fun `portions of a recipe are logged`() {
            every { diary.log(context, any(), date, Meal.LUNCH, any()) } returns Outcome.success(EntryId.parse(ID))

            val body = """{"meal":"LUNCH","recipe":{"id":"$ID","portions":1.5}}"""
            call("POST", "/v1/diary/2026-12-01/entries", body).status shouldBe 201

            verify { diary.log(context, any(), date, Meal.LUNCH, Intake.Dish(shake.id, quantity("1.5"))) }
        }

        @Test
        fun `a target is proposed from measures`() {
            val body = """"sex":"FEMALE","age":30,"heightCm":165,"weightKg":60,"activity":"LIGHT","aim":"KEEP""""

            call("POST", PROPOSALS, "{$body}").contentAsString shouldBe GOAL
            val split = """"split":{"proteinPercent":40,"fatPercent":60}"""
            call("POST", PROPOSALS, "{$body,$split}").contentAsString shouldBe
                """{"energyKcal":1820,"proteinG":182,"carbohydrateG":0,"fatG":121}"""
        }

        @ParameterizedTest
        @CsvSource(
            "/sex, ~sex~:~X~",
            "/age, ~age~:17",
            "/heightCm, ~heightCm~:1.65",
            "/weightKg, ~weightKg~:null",
            "/activity, ~activity~:null",
            "/aim, ~aim~:~STARVE~",
            "/split, ~split~:{~fatPercent~:90}",
        )
        fun `measures that make no sense are named`(
            pointer: String,
            wrong: String,
        ) {
            val right =
                listOf(
                    "~sex~:~MALE~",
                    "~age~:30",
                    "~heightCm~:165",
                    "~weightKg~:60",
                    "~activity~:~HIGH~",
                    "~aim~:~GAIN~",
                )
            val fields = right.filterNot { it.substringBefore(":") == wrong.substringBefore(":") } + wrong

            val response = call("POST", PROPOSALS, fields.joinToString(",", "{", "}").replace("~", "\""))

            response.status shouldBe 422
            response.contentAsString shouldContain "\"pointer\":\"$pointer\""
        }

        @Test
        fun `recipes are listed and read for a number of people`() {
            every { recipes.newest(context, null) } returns Page(listOf(shake), Cursor(ID))
            every { recipes.newest(context, shake.id) } returns Page(emptyList(), null)
            every { recipes.find(context, shake.id, null) } returns Outcome.success(shake)
            every { recipes.find(context, shake.id, quantity("4")) } returns
                Outcome.success(shake.scaledTo(quantity("4"))!!)
            val summary =
                """{"id":"$ID","name":"Shake","portions":2,"shared":true,"mine":false,""" +
                    """"perPortion":{"energyKcal":61.5}}"""

            call("GET", "/v1/recipes").contentAsString shouldBe """{"items":[$summary],"nextCursor":"$ID"}"""
            call("GET", "/v1/recipes?cursor=$ID").contentAsString shouldBe """{"items":[],"nextCursor":null}"""
            call("GET", "/v1/recipes?cursor=x").status shouldBe 400
            call("GET", "/v1/recipes/$ID").contentAsString shouldBe
                """{"recipe":$summary,"ingredients":[{"foodId":"$ID","name":"Milk","brand":null,"amount":200,""" +
                """"measure":"ML","nutrients":{"energyKcal":123}}]}"""
            call("GET", "/v1/recipes/$ID?portions=4").contentAsString shouldContain """"amount":400"""
            listOf("0", "x", "1e99999999").forEach {
                call("GET", "/v1/recipes/$ID?portions=$it").status shouldBe 400
            }
        }

        @Test
        fun `a recipe is written down and removed`() {
            every { recipes.add(context, IdempotencyKey("attempt-1"), any()) } returns Outcome.success(shake.id)
            every { recipes.remove(context, shake.id) } returns Outcome.success(Unit)

            val body = """{"name":"Shake","portions":2,"ingredients":[{"id":"$ID","amount":200}]}"""
            call("POST", "/v1/recipes", body).contentAsString shouldBe """{"id":"$ID"}"""
            call("DELETE", "/v1/recipes/$ID").status shouldBe 204

            val food = Intake.Food(milk.id, Helping.Measured(quantity("200")))
            verify { recipes.add(context, any(), Draft(shake.name, quantity("2"), listOf(food), shared = false)) }
        }

        @ParameterizedTest
        @CsvSource(
            delimiter = '|',
            value = [
                """/name|{"name":" ","portions":2,"ingredients":[{"id":"$ID","amount":200}]}""",
                """/portions|{"name":"a","ingredients":[{"id":"$ID","amount":200}]}""",
                """/ingredients|{"name":"a","portions":2}""",
                """/ingredients/1|{"name":"a","portions":2,"ingredients":[{"id":"$ID","amount":200},null]}""",
                """/ingredients/0/amount|{"name":"a","portions":2,"ingredients":[{"id":"$ID","amount":0}]}""",
            ],
        )
        fun `a recipe that makes no sense points at the field`(
            pointer: String,
            body: String,
        ) {
            val response = call("POST", "/v1/recipes", body)

            response.status shouldBe 422
            response.contentAsString shouldContain "\"pointer\":\"$pointer\""
        }

        @Test
        fun `foods a recipe cannot have are named in its list`() {
            every { recipes.add(any(), any(), any()) } returns Outcome.failure(Refusal.FOOD_NOT_FOUND)

            val body = """{"name":"Shake","portions":2,"ingredients":[{"id":"$ID","amount":200}],"shared":true}"""
            call("POST", "/v1/recipes", body).contentAsString shouldContain "\"pointer\":\"/ingredients\""
        }

        companion object {
            private val issuer = TestTokenIssuer()

            @JvmStatic
            @DynamicPropertySource
            fun properties(registry: DynamicPropertyRegistry) =
                issuer.register { name, value -> registry.add(name, value) }

            @JvmStatic
            @AfterAll
            fun close() = issuer.close()
        }
    }
