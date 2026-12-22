package io.github.adrianrevilla009.vivara.foodcatalog.adapters.inbound

import io.github.adrianrevilla009.vivara.foodcatalog.application.FindFoods
import io.github.adrianrevilla009.vivara.foodcatalog.application.ManageOwnFoods
import io.github.adrianrevilla009.vivara.foodcatalog.application.Refusal
import io.github.adrianrevilla009.vivara.foodcatalog.application.SearchText
import io.github.adrianrevilla009.vivara.foodcatalog.domain.Barcode
import io.github.adrianrevilla009.vivara.foodcatalog.domain.Food
import io.github.adrianrevilla009.vivara.foodcatalog.domain.FoodFacts
import io.github.adrianrevilla009.vivara.foodcatalog.domain.FoodId
import io.github.adrianrevilla009.vivara.foodcatalog.domain.Label
import io.github.adrianrevilla009.vivara.foodcatalog.domain.Nutrient
import io.github.adrianrevilla009.vivara.foodcatalog.domain.Nutrition
import io.github.adrianrevilla009.vivara.foodcatalog.domain.Origin
import io.github.adrianrevilla009.vivara.foodcatalog.domain.Serving
import io.github.adrianrevilla009.vivara.foodcatalog.domain.Source
import io.github.adrianrevilla009.vivara.platform.idempotency.IdempotencyKey
import io.github.adrianrevilla009.vivara.platform.kernel.Outcome
import io.github.adrianrevilla009.vivara.platform.kernel.getOrNull
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.kernel.id.UuidV7
import io.github.adrianrevilla009.vivara.platform.testing.security.TestTokenIssuer
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.mockk.clearAllMocks
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.ValueSource
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.autoconfigure.EnableAutoConfiguration
import org.springframework.boot.kafka.autoconfigure.KafkaAutoConfiguration
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.http.MediaType
import org.springframework.mock.web.MockHttpServletResponse
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import java.math.BigDecimal

@SpringBootTest(classes = [FoodControllerTest.App::class])
@AutoConfigureMockMvc
class FoodControllerTest
    @Autowired
    constructor(
        private val mvc: MockMvc,
        private val find: FindFoods,
        private val manage: ManageOwnFoods,
    ) {
        @EnableAutoConfiguration(
            exclude = [KafkaAutoConfiguration::class],
            excludeName = ["io.github.adrianrevilla009.vivara.platform.messaging.MessagingAutoConfiguration"],
        )
        @Import(FoodController::class)
        class App {
            @Bean
            fun find() = mockk<FindFoods>()

            @Bean
            fun manage() = mockk<ManageOwnFoods>()
        }

        private val id = FoodId(UuidV7.generate())
        private val glass = Serving.of(Label.of("glass")!!, BigDecimal(200))!!
        private val facts =
            FoodFacts(
                name = Label.of("Whole milk")!!,
                brand = Label.of("Casa"),
                barcode = Barcode.of("8480000109262"),
                nutrition = Nutrition.per100(mapOf(Nutrient.ENERGY to BigDecimal("61.5"))).getOrNull()!!,
                servings = listOf(glass),
            )
        private val milk = Food(id, facts, Origin.Global(Source.OPEN_FOOD_FACTS, "848"))

        @BeforeEach
        fun reset() = clearAllMocks()

        private fun call(request: MockHttpServletRequestBuilder): MockHttpServletResponse =
            mvc
                .perform(
                    request.header(
                        "Authorization",
                        "Bearer ${issuer.token("${TenantId.new()}", "${UuidV7.generate()}")}",
                    ),
                ).andReturn()
                .response

        private fun add(body: String) =
            call(
                post("/v1/foods")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(body)
                    .header("Idempotency-Key", "attempt-1"),
            )

        @Test
        fun `a search answers with foods, their nutrients and their source`() {
            every { find.search(any(), SearchText.of("leche entera")!!, 20) } returns listOf(milk)

            val response = call(get("/v1/foods").param("q", "Leche entera"))

            response.status shouldBe 200
            response.contentAsString shouldContain "\"energyKcal\":61.5"
            response.contentAsString shouldContain "\"licence\":\"ODbL-1.0\""
            response.contentAsString shouldContain "{\"label\":\"glass\",\"amount\":200}"
        }

        @ParameterizedTest
        @CsvSource("a, 20", "milk, 0", "milk, 51", "milk, many")
        fun `a search nobody can answer is a bad request`(
            text: String,
            limit: String,
        ) {
            call(get("/v1/foods").param("q", text).param("limit", limit)).status shouldBe 400
        }

        @Test
        fun `a missing search text is a bad request, a missing token is refused`() {
            call(get("/v1/foods")).status shouldBe 400
            mvc
                .perform(get("/v1/foods").param("q", "milk"))
                .andReturn()
                .response.status shouldBe 401
        }

        @Test
        fun `one food is found by id and by barcode`() {
            every { find.find(any(), id) } returns milk
            every { find.withBarcode(any(), facts.barcode!!) } returns null

            call(get("/v1/foods/$id")).status shouldBe 200
            call(get("/v1/foods/nonsense")).status shouldBe 400
            call(get("/v1/barcodes/8480000109262")).status shouldBe 404
            call(get("/v1/barcodes/8480000109263")).status shouldBe 400
        }

        @Test
        fun `a new food carries everything that was sent`() {
            every { manage.add(any(), any(), any(), any()) } returns Outcome.success(id)

            val response =
                add(
                    """{"name":"Whole milk","brand":"Casa","barcode":"8480000109262","basis":"G","shared":true,
                       "nutrition":{"energyKcal":61.5},"servings":[{"label":"glass","amount":200}]}""",
                )

            response.status shouldBe 201
            response.getHeader("Location") shouldBe "/v1/foods/$id"
            verify { manage.add(any(), IdempotencyKey("attempt-1"), facts, true) }
        }

        @ParameterizedTest
        @CsvSource(
            delimiter = '|',
            value = [
                "/name           | {}",
                "/name           | {'name':' ','nutrition':{'energyKcal':1}}",
                "/brand          | {'name':'a','brand':'','nutrition':{'energyKcal':1}}",
                "/barcode        | {'name':'a','barcode':'1','nutrition':{'energyKcal':1}}",
                "/basis          | {'name':'a','basis':'KG','nutrition':{'energyKcal':1}}",
                "/nutrition      | {'name':'a'}",
                "/nutrition      | {'name':'a','nutrition':{'energyKcal':-1}}",
                "/nutrition      | {'name':'a','nutrition':{'energyKcal':1,'saltG':101}}",
                "/nutrition      | {'name':'a','nutrition':{'energyKcal':1,'magicG':1}}",
                "/nutrition      | {'name':'a','nutrition':{'energyKcal':1,'fatG':60,'proteinG':60}}",
                "/nutrition/fatG | {'name':'a','nutrition':{'energyKcal':1,'fatG':null}}",
                "/nutrition      | {'name':'a','nutrition':{'energyKcal':1e-999999999}}",
                "/nutrition      | {'name':'a','nutrition':{'energyKcal':1,'fatG':1,'saturatedFatG':9}}",
                "/servings/0/label  | {'name':'a','nutrition':{'energyKcal':1},'servings':[null]}",
                "/servings/0/label  | {'name':'a','nutrition':{'energyKcal':1},'servings':[{'amount':1}]}",
                "/servings/0/amount | {'name':'a','nutrition':{'energyKcal':1},'servings':[{'label':'a','amount':0}]}",
            ],
            quoteCharacter = '`',
        )
        fun `a wrong field is named`(
            pointer: String,
            body: String,
        ) {
            val response = add(body.replace('\'', '"'))

            response.status shouldBe 422
            response.contentAsString shouldContain "\"pointer\":\"$pointer\""
        }

        @Test
        fun `a tiny number that is huge when written out is refused`() {
            val serving = """{"label":"a","amount":1e-999999999}"""

            add("""{"name":"a","nutrition":{"energyKcal":1},"servings":[$serving]}""").contentAsString shouldContain
                "\"pointer\":\"/servings/0/amount\""
        }

        @Test
        fun `too many servings are refused`() {
            val servings = List(Serving.LIMIT + 1) { """{"label":"a","amount":1}""" }

            add("""{"name":"a","nutrition":{"energyKcal":1},"servings":$servings}""").contentAsString shouldContain
                "\"pointer\":\"/servings\""
        }

        @ParameterizedTest
        @CsvSource("NOT_ALLOWED, 403", "NOT_FOUND, 404", "KEY_REUSED, 409", "LIMIT_REACHED, 409")
        fun `refusals have their status`(
            refusal: Refusal,
            status: Int,
        ) {
            every { manage.remove(any(), id) } returns Outcome.failure(refusal)
            every { manage.add(any(), any(), any(), any()) } returns Outcome.failure(refusal)

            call(delete("/v1/foods/$id")).status shouldBe status
            add("""{"name":"a","nutrition":{"energyKcal":1}}""").status shouldBe status
        }

        @ParameterizedTest
        @ValueSource(strings = ["short", "has spaces in it"])
        fun `a key of the wrong form is a bad request`(key: String) {
            call(
                post("/v1/foods")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("""{"name":"a","nutrition":{"energyKcal":1}}""")
                    .header("Idempotency-Key", key),
            ).status shouldBe 400
        }

        companion object {
            private val issuer = TestTokenIssuer()

            @JvmStatic
            @DynamicPropertySource
            fun properties(registry: DynamicPropertyRegistry) =
                issuer.register { name, value -> registry.add(name, value) }
        }
    }
