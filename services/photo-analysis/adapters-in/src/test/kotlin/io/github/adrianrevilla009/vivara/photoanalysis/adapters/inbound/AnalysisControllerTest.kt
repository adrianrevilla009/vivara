package io.github.adrianrevilla009.vivara.photoanalysis.adapters.inbound

import io.github.adrianrevilla009.vivara.photoanalysis.application.AskAboutFood
import io.github.adrianrevilla009.vivara.photoanalysis.application.Refusal
import io.github.adrianrevilla009.vivara.photoanalysis.domain.Allowance
import io.github.adrianrevilla009.vivara.photoanalysis.domain.Analysis
import io.github.adrianrevilla009.vivara.photoanalysis.domain.AnalysisId
import io.github.adrianrevilla009.vivara.photoanalysis.domain.Candidate
import io.github.adrianrevilla009.vivara.photoanalysis.domain.Confidence
import io.github.adrianrevilla009.vivara.photoanalysis.domain.Eaten
import io.github.adrianrevilla009.vivara.photoanalysis.domain.Effort
import io.github.adrianrevilla009.vivara.photoanalysis.domain.Failure
import io.github.adrianrevilla009.vivara.photoanalysis.domain.FoodId
import io.github.adrianrevilla009.vivara.photoanalysis.domain.FoodName
import io.github.adrianrevilla009.vivara.photoanalysis.domain.Grams
import io.github.adrianrevilla009.vivara.photoanalysis.domain.Kind
import io.github.adrianrevilla009.vivara.photoanalysis.domain.Language
import io.github.adrianrevilla009.vivara.photoanalysis.domain.Micros
import io.github.adrianrevilla009.vivara.photoanalysis.domain.Plan
import io.github.adrianrevilla009.vivara.photoanalysis.domain.Reading
import io.github.adrianrevilla009.vivara.photoanalysis.domain.Sentence
import io.github.adrianrevilla009.vivara.photoanalysis.domain.State
import io.github.adrianrevilla009.vivara.photoanalysis.domain.Usage
import io.github.adrianrevilla009.vivara.photoanalysis.domain.Verdict
import io.github.adrianrevilla009.vivara.platform.idempotency.IdempotencyKey
import io.github.adrianrevilla009.vivara.platform.kernel.Outcome
import io.github.adrianrevilla009.vivara.platform.kernel.context.Actor
import io.github.adrianrevilla009.vivara.platform.kernel.context.RequestContext
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.kernel.time.TimeSource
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
import org.junit.jupiter.params.provider.ValueSource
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
import java.time.Instant
import java.util.UUID

private const val ID = "0195d3a0-0000-7000-8000-000000000001"
private const val PHOTOS = "/v1/photos?language=en"
private const val SENTENCES = "/v1/sentences?language=es"

@SpringBootTest(classes = [AnalysisControllerTest.App::class])
@AutoConfigureMockMvc
class AnalysisControllerTest
    @Autowired
    constructor(
        private val mvc: MockMvc,
        private val ask: AskAboutFood,
    ) {
        @EnableAutoConfiguration(
            exclude = [KafkaAutoConfiguration::class],
            excludeName = ["io.github.adrianrevilla009.vivara.platform.messaging.MessagingAutoConfiguration"],
        )
        @Import(AnalysisController::class)
        class App {
            @Bean
            fun ask() = mockk<AskAboutFood>()

            @Bean
            fun time() = TimeSource { NOW }
        }

        private val tenant = TenantId.new()
        private val ana = ActorId.new()
        private val context = RequestContext(tenant, Actor.User(ana))
        private val key = IdempotencyKey("attempt-1")
        private val id = AnalysisId.parse(ID)

        @BeforeEach
        fun reset() = clearAllMocks()

        private fun call(
            method: String,
            path: String,
            body: ByteArray? = null,
            type: MediaType = MediaType.APPLICATION_JSON,
        ) = mvc
            .perform(
                request(HttpMethod.valueOf(method), path)
                    .header("Authorization", "Bearer ${issuer.token("$tenant", "$ana")}")
                    .header("Idempotency-Key", "attempt-1")
                    .apply { body?.let { contentType(type).content(it) } },
            ).andReturn()
            .response

        private fun call(
            method: String,
            path: String,
            body: String,
        ) = call(method, path, body.toByteArray())

        @Test
        fun `a photo is asked about`() {
            val file = byteArrayOf(1, 2, 3)
            every { ask.photo(context, key, file, Language.ENGLISH) } returns Outcome.success(id)

            val answer = call("POST", PHOTOS, file, MediaType.IMAGE_JPEG)

            answer.status shouldBe 202
            answer.contentAsString shouldBe """{"id":"$ID"}"""
        }

        @Test
        fun `what is no photo, too large or in no known language is not asked`() {
            call("POST", PHOTOS, ByteArray(5 * 1024 * 1024 + 1), MediaType.IMAGE_PNG).status shouldBe 400
            call("POST", PHOTOS, byteArrayOf(1), MediaType.IMAGE_GIF).status shouldBe 415
            call("POST", "/v1/photos?language=fr", byteArrayOf(1), MediaType.IMAGE_PNG).status shouldBe 400
            verify(exactly = 0) { ask.photo(any(), any(), any(), any()) }
        }

        @Test
        fun `a sentence is asked about, on its own or after another analysis`() {
            val sentence = Sentence.of("dos huevos")!!
            every { ask.sentence(context, key, sentence, Language.SPANISH, any()) } returns Outcome.success(id)

            call("POST", SENTENCES, """{"text":" dos huevos "}""").status shouldBe 202
            call("POST", SENTENCES, """{"text":"dos huevos","after":"$ID"}""").status shouldBe 202

            listOf(null, id).forEach { verify { ask.sentence(context, key, sentence, Language.SPANISH, it) } }
            listOf("{}", """{"text":"x"}""").forEach {
                call("POST", SENTENCES, it).run {
                    status shouldBe 422
                    contentAsString shouldContain "/text"
                }
            }
        }

        @ParameterizedTest
        @CsvSource(
            "NO_CONSENT, 403, photo-analysis.consent-needed",
            "NO_PHOTO, 422, platform.validation-failed",
            "NOT_FOUND, 404, platform.not-found",
            "NOT_READ, 409, photo-analysis.not-read",
            "WRONG_CANDIDATE, 422, /eaten",
            "SPENT_TODAY, 429, photo-analysis.spent-today",
            "SPENT_THIS_MONTH, 429, photo-analysis.spent-this-month",
            "KEY_REUSED, 409, platform.idempotency-key-reused",
        )
        fun `every refusal says what is wrong`(
            refusal: Refusal,
            status: Int,
            code: String,
        ) {
            every { ask.photo(any(), any(), any(), any()) } returns Outcome.failure(refusal)

            val answer = call("POST", PHOTOS, byteArrayOf(1), MediaType.IMAGE_PNG)

            answer.status shouldBe status
            answer.contentAsString shouldContain code
        }

        @Test
        fun `an analysis is shown as it is`() {
            val egg = Candidate(FoodName.of("Egg")!!, Grams(60), Confidence(90))
            val reading = Reading("secret-model", "food-photo/v1", listOf(egg), Effort(1, 2, 3, Micros(4)))
            val waiting = Analysis(id, ana, Kind.PHOTO, Language.ENGLISH, null, null, "f", NOW)

            fun shown(state: State): String {
                every { ask.find(context, id) } returns Outcome.success(waiting.copy(state = state))
                return call("GET", "/v1/analyses/$ID").contentAsString
            }

            shown(State.Waiting) shouldBe
                """{"id":"$ID","kind":"PHOTO","state":"WAITING","why":null,"candidates":[]}"""
            shown(State.Failed(Failure.BUDGET, NOW)) shouldBe
                """{"id":"$ID","kind":"PHOTO","state":"FAILED","why":"BUDGET","candidates":[]}"""
            shown(State.Read(reading, NOW)) shouldBe
                """{"id":"$ID","kind":"PHOTO","state":"READ","why":null,""" +
                """"candidates":[{"name":"Egg","grams":60,"confidence":90}]}"""
            call("GET", "/v1/analyses/x").status shouldBe 400
        }

        @Test
        fun `a verdict is handed on`() {
            val eaten =
                listOf(
                    Eaten(0, FoodName.of("Egg")!!, Grams(55), FoodId(UUID.fromString(ID))),
                    Eaten(null, FoodName.of("Oil")!!, Grams(5), null),
                )
            every { ask.judge(context, id, Verdict(eaten, NOW)) } returns Outcome.success(Unit)
            val body =
                """{"eaten":[{"candidate":0,"name":"Egg","grams":55,"foodId":"$ID"},{"name":"Oil","grams":5}]}"""

            call("PUT", "/v1/analyses/$ID/verdict", body).status shouldBe 204
        }

        @ParameterizedTest
        @ValueSource(
            strings = [
                "{} /eaten",
                """{"eaten":[{"grams":5}]} /eaten/0/name""",
                """{"eaten":[{"name":"Egg","grams":5},{"name":"Egg","grams":0}]} /eaten/1/grams""",
                """{"eaten":[{"candidate":0,"name":"A","grams":5},{"candidate":0,"name":"B","grams":5}]} /eaten""",
            ],
        )
        fun `a verdict that says nothing is not one`(case: String) {
            val answer = call("PUT", "/v1/analyses/$ID/verdict", case.substringBeforeLast(' '))

            answer.status shouldBe 422
            answer.contentAsString shouldContain "\"${case.substringAfterLast(' ')}\""
        }

        @Test
        fun `people see what is left, and take back what they asked`() {
            every { ask.allowance(context) } returns Allowance(Plan.STARTER, Usage(3, 40))
            every { ask.remove(context, id) } returns Unit

            call("GET", "/v1/allowance").contentAsString shouldBe """{"leftToday":27,"leftThisMonth":60}"""
            call("DELETE", "/v1/analyses/$ID").status shouldBe 204
            verify { ask.remove(context, id) }
        }

        companion object {
            private val NOW = Instant.parse("2026-12-01T10:00:00Z")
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
