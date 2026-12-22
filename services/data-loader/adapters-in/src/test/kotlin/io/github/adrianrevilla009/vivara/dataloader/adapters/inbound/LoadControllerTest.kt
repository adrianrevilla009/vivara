package io.github.adrianrevilla009.vivara.dataloader.adapters.inbound

import io.github.adrianrevilla009.vivara.dataloader.application.LoadFoods
import io.github.adrianrevilla009.vivara.dataloader.application.Refusal
import io.github.adrianrevilla009.vivara.dataloader.domain.Defect
import io.github.adrianrevilla009.vivara.dataloader.domain.Rejected
import io.github.adrianrevilla009.vivara.dataloader.domain.Run
import io.github.adrianrevilla009.vivara.dataloader.domain.RunId
import io.github.adrianrevilla009.vivara.dataloader.domain.RunState
import io.github.adrianrevilla009.vivara.dataloader.domain.Source
import io.github.adrianrevilla009.vivara.dataloader.domain.Tally
import io.github.adrianrevilla009.vivara.platform.idempotency.IdempotencyKey
import io.github.adrianrevilla009.vivara.platform.kernel.Outcome
import io.github.adrianrevilla009.vivara.platform.kernel.context.Actor
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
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
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.http.HttpMethod
import org.springframework.http.MediaType
import org.springframework.scheduling.config.ScheduledTaskRegistrar
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request
import java.time.Instant
import java.util.UUID

@SpringBootTest(classes = [LoadControllerTest.App::class])
@AutoConfigureMockMvc
class LoadControllerTest
    @Autowired
    constructor(
        private val mvc: MockMvc,
        private val load: LoadFoods,
    ) {
        @EnableAutoConfiguration
        @Import(LoadController::class)
        class App {
            @Bean
            fun load() = mockk<LoadFoods>()
        }

        private val person = ActorId.new()
        private val operator = root.token(null, "$person")
        private val id = RunId(UUID(0, 7))
        private val key = "attempt-1"

        @BeforeEach
        fun reset() = clearAllMocks()

        private fun call(
            method: String,
            path: String = "",
            body: String? = null,
            token: String = operator,
        ) = mvc
            .perform(
                request(HttpMethod.valueOf(method), "/v1/root/loads$path")
                    .header("Authorization", "Bearer $token")
                    .header("Idempotency-Key", key)
                    .apply { body?.let { contentType(MediaType.APPLICATION_JSON).content(it) } },
            ).andReturn()
            .response

        private fun start(source: String = "USDA") = call("POST", body = """{"source":"$source"}""")

        @Test
        fun `an operator starts a load`() {
            every { load.start(any(), any(), any()) } returns Outcome.success(id)

            val response = start()

            response.status shouldBe 202
            response.contentAsString shouldBe """{"id":"$id"}"""
            verify { load.start(Actor.Operator(person), IdempotencyKey(key), Source.USDA) }
        }

        @ParameterizedTest
        @CsvSource(
            "NOT_OFFERED, 409, data-loader.source-not-offered",
            "ALREADY_RUNNING, 409, data-loader.already-running",
            "KEY_REUSED, 409, platform.idempotency-key-reused",
        )
        fun `a refusal is a problem with its own code`(
            refusal: Refusal,
            status: Int,
            code: String,
        ) {
            every { load.start(any(), any(), any()) } returns Outcome.failure(refusal)

            start().let {
                it.status shouldBe status
                it.contentAsString shouldContain "\"code\":\"$code\""
            }
        }

        @Test
        fun `an unknown source is not accepted`() {
            start("WIKIPEDIA").status shouldBe 422
            call("POST", body = "{}").status shouldBe 422
        }

        @Test
        fun `loads are listed with what they did`() {
            val at = Instant.parse("2026-12-01T03:00:00.123Z")
            every { load.latest(50) } returns
                listOf(Run(id, Source.USDA, RunState.FAILED, at, at, Tally(9, 2, 5), "It broke"))

            call("GET").contentAsString shouldBe
                """{"items":[{"id":"$id","source":"USDA","state":"FAILED","startedAt":"$at","finishedAt":"$at",""" +
                """"read":9,"rejected":2,"sent":5,"failure":"It broke"}]}"""
        }

        @Test
        fun `rejected records come in pages`() {
            every { load.rejected(id, 4, 1) } returns listOf(Rejected(5, "gtin:1", Defect.NO_ENERGY))
            every { load.rejected(id, 0, 50) } returns emptyList()

            call("GET", "/$id/rejected?cursor=4&limit=1").contentAsString shouldBe
                """{"items":[{"position":5,"sourceId":"gtin:1","defect":"NO_ENERGY"}],"next":"5"}"""
            call("GET", "/$id/rejected").contentAsString shouldBe """{"items":[],"next":null}"""
        }

        @Test
        fun `an unknown load is not found`() {
            every { load.rejected(any(), any(), any()) } returns null

            call("GET", "/$id/rejected").status shouldBe 404
        }

        @ParameterizedTest
        @ValueSource(
            strings = ["/7/rejected", "/%s/rejected?cursor=x", "/%s/rejected?cursor=-1", "/%s/rejected?limit=201"],
        )
        fun `parameters that are not valid are refused`(path: String) {
            call("GET", path.format(id)).status shouldBe 400
        }

        @Test
        fun `somebody of a tenant is no operator`() {
            val member = issuer.token("${UUID.randomUUID()}", "$person")

            call("GET", token = member).status shouldBe 401
            call("POST", body = """{"source":"USDA"}""", token = member).status shouldBe 401
        }

        @Test
        fun `a schedule starts the loads it names, and only those`() {
            every { load.start(any(), any(), any()) } returnsMany
                listOf(Outcome.success(id), Outcome.failure(Refusal.ALREADY_RUNNING))
            val loads = mapOf(Source.USDA to "0 0 3 1 * *", Source.OPEN_FOOD_FACTS to " ")
            val tasks = ScheduledTaskRegistrar()

            LoadSchedule(load, ScheduleProperties(loads)).configureTasks(tasks)
            val task = tasks.cronTaskList.single()
            repeat(2) { task.runnable.run() }

            task.expression shouldBe "0 0 3 1 * *"
            tasks.fixedDelayTaskList.size shouldBe 1
            verify(exactly = 2) { load.start(Actor.System, any(), Source.USDA) }
        }

        companion object {
            private val issuer = TestTokenIssuer()
            private val root = TestTokenIssuer("https://auth.test/realms/root")

            @JvmStatic
            @DynamicPropertySource
            fun properties(registry: DynamicPropertyRegistry) =
                listOf(issuer::register, root::registerRoot)
                    .forEach { register -> register { name, value -> registry.add(name, value) } }

            @JvmStatic
            @AfterAll
            fun close() {
                issuer.close()
                root.close()
            }
        }
    }
