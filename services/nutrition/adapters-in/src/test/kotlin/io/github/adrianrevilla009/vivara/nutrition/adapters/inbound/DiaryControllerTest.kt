package io.github.adrianrevilla009.vivara.nutrition.adapters.inbound

import io.github.adrianrevilla009.vivara.nutrition.application.Change
import io.github.adrianrevilla009.vivara.nutrition.application.Copy
import io.github.adrianrevilla009.vivara.nutrition.application.Day
import io.github.adrianrevilla009.vivara.nutrition.application.Helping
import io.github.adrianrevilla009.vivara.nutrition.application.Intake
import io.github.adrianrevilla009.vivara.nutrition.application.KeepDiary
import io.github.adrianrevilla009.vivara.nutrition.application.Refusal
import io.github.adrianrevilla009.vivara.nutrition.domain.Content
import io.github.adrianrevilla009.vivara.nutrition.domain.Entry
import io.github.adrianrevilla009.vivara.nutrition.domain.EntryId
import io.github.adrianrevilla009.vivara.nutrition.domain.FoodId
import io.github.adrianrevilla009.vivara.nutrition.domain.Meal
import io.github.adrianrevilla009.vivara.nutrition.domain.Measure
import io.github.adrianrevilla009.vivara.nutrition.domain.NutrientKey
import io.github.adrianrevilla009.vivara.nutrition.domain.Nutrients
import io.github.adrianrevilla009.vivara.nutrition.domain.Quantity
import io.github.adrianrevilla009.vivara.nutrition.domain.Totals
import io.github.adrianrevilla009.vivara.platform.idempotency.IdempotencyKey
import io.github.adrianrevilla009.vivara.platform.kernel.Outcome
import io.github.adrianrevilla009.vivara.platform.kernel.context.Actor
import io.github.adrianrevilla009.vivara.platform.kernel.context.RequestContext
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.testing.security.TestTokenIssuer
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.mockk.clearAllMocks
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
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
import java.util.UUID

private const val DATE = "2026-12-01"
private const val ENTRIES = "/v1/diary/$DATE/entries"
private const val COPIES = "/v1/diary/$DATE/copies"
private const val ID = "0195d3a0-0000-7000-8000-000000000001"

@SpringBootTest(classes = [DiaryControllerTest.App::class])
@AutoConfigureMockMvc
class DiaryControllerTest
    @Autowired
    constructor(
        private val mvc: MockMvc,
        private val diary: KeepDiary,
    ) {
        @EnableAutoConfiguration(
            exclude = [KafkaAutoConfiguration::class],
            excludeName = ["io.github.adrianrevilla009.vivara.platform.messaging.MessagingAutoConfiguration"],
        )
        @Import(DiaryController::class)
        class App {
            @Bean
            fun diary() = mockk<KeepDiary>()
        }

        private val tenant = TenantId.new()
        private val ana = ActorId.new()
        private val context = RequestContext(tenant, Actor.User(ana))
        private val date = LocalDate.parse(DATE)
        private val key = "attempt-1"

        @BeforeEach
        fun reset() = clearAllMocks()

        private fun call(
            method: String,
            path: String,
            body: String? = null,
        ) = mvc
            .perform(
                request(HttpMethod.valueOf(method), path)
                    .header("Authorization", "Bearer ${issuer.token("$tenant", "$ana")}")
                    .header("Idempotency-Key", key)
                    .apply { body?.let { contentType(MediaType.APPLICATION_JSON).content(it) } },
            ).andReturn()
            .response

        private fun quantity(amount: String) = Quantity.of(BigDecimal(amount))!!

        private fun logged(): Intake {
            val intake = slot<Intake>()
            verify { diary.log(context, IdempotencyKey(key), date, Meal.LUNCH, capture(intake)) }
            return intake.captured
        }

        @Test
        fun `a day shows its entries, rounded, and what is missing in the totals`() {
            val per100 =
                Nutrients(
                    mapOf(
                        NutrientKey.ENERGY to BigDecimal("61.5"),
                        NutrientKey.FAT to BigDecimal("3.333"),
                    ),
                )
            val at = Instant.parse("2026-12-01T08:00:00.123Z")
            val milk = Content.Food(FoodId.parse(ID), "Milk", null, quantity("50.5"), Measure.ML, per100)
            val quick = Content.Quick.of(null, mapOf(NutrientKey.ENERGY to BigDecimal("800")))!!
            val entries = listOf(milk, quick).map { Entry(EntryId.parse(ID), date, Meal.SNACK, it, at) }
            every { diary.day(context, date) } returns
                Day(date, entries, Totals.of(entries), target = null, canLog = false)

            call("GET", "/v1/diary/$DATE").contentAsString shouldBe
                """{"date":"$DATE","canLog":false,"target":null,"entries":[""" +
                """{"id":"$ID","meal":"SNACK","kind":"FOOD","name":"Milk","brand":null,"foodId":"$ID",""" +
                """"recipeId":null,"amount":50.5,"measure":"ML",""" +
                """"nutrients":{"energyKcal":31.058,"fatG":1.683},"loggedAt":"$at"},""" +
                """{"id":"$ID","meal":"SNACK","kind":"QUICK","name":null,"brand":null,"foodId":null,""" +
                """"recipeId":null,"amount":null,"measure":null,"nutrients":{"energyKcal":800},"loggedAt":"$at"}],""" +
                """"totals":{"energyKcal":831.058,"fatG":1.683},"incomplete":["fatG"]}"""
        }

        @Test
        fun `a food is logged by amount or by servings`() {
            every { diary.log(any(), any(), any(), any(), any()) } returns Outcome.success(EntryId.parse(ID))

            val response = call("POST", ENTRIES, """{"meal":"LUNCH","food":{"id":"$ID","amount":120.5}}""")
            response.status shouldBe 201
            response.contentAsString shouldBe """{"id":"$ID"}"""
            logged() shouldBe Intake.Food(FoodId.parse(ID), Helping.Measured(quantity("120.5")))

            clearAllMocks()
            every { diary.log(any(), any(), any(), any(), any()) } returns Outcome.success(EntryId.parse(ID))
            call("POST", ENTRIES, """{"meal":"LUNCH","food":{"id":"$ID","servings":{"label":"cup","count":0.5}}}""")
            logged() shouldBe Intake.Food(FoodId.parse(ID), Helping.Servings("cup", quantity("0.5")))
        }

        @Test
        fun `calories are logged by hand`() {
            every { diary.log(any(), any(), any(), any(), any()) } returns Outcome.success(EntryId.parse(ID))

            call("POST", ENTRIES, """{"meal":"LUNCH","quick":{"name":"Pizza","energyKcal":800,"fatG":30}}""")

            val amounts = mapOf(NutrientKey.ENERGY to BigDecimal("800"), NutrientKey.FAT to BigDecimal("30"))
            logged() shouldBe Intake.Quick(Content.Quick.of("Pizza", amounts)!!)
        }

        @ParameterizedTest
        @CsvSource(
            delimiter = '|',
            value = [
                """/meal|{"food":{"id":"$ID","amount":1}}""",
                """/meal|{"meal":"TEA","food":{"id":"$ID","amount":1}}""",
                """''|{"meal":"LUNCH"}""",
                """''|{"meal":"LUNCH","food":{"id":"$ID","amount":1},"quick":{"energyKcal":1}}""",
                """/food/id|{"meal":"LUNCH","food":{"id":"7","amount":1}}""",
                """/food/id|{"meal":"LUNCH","food":{"amount":1}}""",
                """/food|{"meal":"LUNCH","food":{"id":"$ID"}}""",
                """/food|{"meal":"LUNCH","food":{"id":"$ID","amount":1,"servings":{"label":"a","count":1}}}""",
                """/food/amount|{"meal":"LUNCH","food":{"id":"$ID","amount":0}}""",
                """/food/amount|{"meal":"LUNCH","food":{"id":"$ID","amount":1e-999999}}""",
                """/food/servings/count|{"meal":"LUNCH","food":{"id":"$ID","servings":{"label":"a","count":-1}}}""",
                """/food/servings/label|{"meal":"LUNCH","food":{"id":"$ID","servings":{"count":1}}}""",
                """/recipe/id|{"meal":"LUNCH","recipe":{"portions":1}}""",
                """/recipe/portions|{"meal":"LUNCH","recipe":{"id":"$ID"}}""",
                """/quick|{"meal":"LUNCH","quick":{"proteinG":1}}""",
            ],
        )
        fun `a request that makes no sense points at the field`(
            pointer: String,
            body: String,
        ) {
            val response = call("POST", ENTRIES, body)

            response.status shouldBe 422
            response.contentAsString shouldContain "\"pointer\":\"$pointer\""
        }

        @Test
        fun `a day or a meal is copied`() {
            val from = LocalDate.parse("2026-11-30")
            every { diary.copy(context, IdempotencyKey(key), date, Copy(from)) } returns Outcome.success(3)
            every { diary.copy(context, any(), date, Copy(from, Meal.LUNCH, Meal.DINNER)) } returns Outcome.success(1)

            call("POST", COPIES, """{"from":"2026-11-30"}""").contentAsString shouldBe """{"entries":3}"""
            call("POST", COPIES, """{"from":"2026-11-30","meal":"LUNCH","asMeal":"DINNER"}""").status shouldBe 201
            call("POST", COPIES, """{"from":"2026-11-30","asMeal":"DINNER"}""").status shouldBe 422
            call("POST", COPIES, """{"from":"yesterday"}""").status shouldBe 422
        }

        @Test
        fun `an entry is changed and removed`() {
            val id = EntryId.parse(ID)
            every { diary.change(context, id, any()) } returns Outcome.success(Unit)
            every { diary.remove(context, id) } returns Outcome.success(Unit)

            call("PUT", "/v1/entries/$ID", """{"meal":"DINNER","amount":10}""").status shouldBe 204
            call("PUT", "/v1/entries/$ID", """{"meal":"DINNER","quick":{"energyKcal":5}}""").status shouldBe 204
            call("PUT", "/v1/entries/$ID", """{"meal":"DINNER","amount":-1}""").status shouldBe 422
            call("DELETE", "/v1/entries/$ID").status shouldBe 204
            call("DELETE", "/v1/entries/7").status shouldBe 400

            val five = Content.Quick.of(null, mapOf(NutrientKey.ENERGY to BigDecimal("5")))
            verify { diary.change(context, id, Change(Meal.DINNER, quantity("10"))) }
            verify { diary.change(context, id, Change(Meal.DINNER, quick = five)) }
        }

        @ParameterizedTest
        @CsvSource(
            "NO_CONSENT, 403, nutrition.consent-needed",
            "NOT_FOUND, 404, platform.not-found",
            "FOOD_NOT_FOUND, 422, /food/id",
            "RECIPE_NOT_FOUND, 422, /recipe/id",
            "NOT_ALLOWED, 403, platform.forbidden",
            "LIMIT_REACHED, 409, nutrition.too-many-recipes",
            "NO_SUCH_SERVING, 422, /food/servings/label",
            "WRONG_AMOUNT, 422, platform.validation-failed",
            "DAY_FULL, 409, nutrition.day-full",
            "KEY_REUSED, 409, platform.idempotency-key-reused",
        )
        fun `every refusal is a problem people can act on`(
            refusal: Refusal,
            status: Int,
            detail: String,
        ) {
            every { diary.log(any(), any(), any(), any(), any()) } returns Outcome.failure(refusal)

            call("POST", ENTRIES, """{"meal":"LUNCH","quick":{"energyKcal":1}}""").let {
                it.status shouldBe status
                it.contentAsString shouldContain "\"$detail\""
            }
        }

        @ParameterizedTest
        @CsvSource("today", "2026-02-30", "1999-12-31", "2200-01-01")
        fun `a date has to exist`(date: String) {
            call("GET", "/v1/diary/$date").status shouldBe 400
        }

        @Test
        fun `nobody gets in without a token`() {
            mvc
                .perform(request(HttpMethod.GET, "/v1/diary/${UUID.randomUUID()}"))
                .andReturn()
                .response.status shouldBe 401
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
