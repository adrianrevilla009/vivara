package io.github.adrianrevilla009.vivara.reference.adapters.inbound

import io.github.adrianrevilla009.vivara.platform.idempotency.KeyReused
import io.github.adrianrevilla009.vivara.platform.kernel.Outcome
import io.github.adrianrevilla009.vivara.platform.kernel.context.Actor
import io.github.adrianrevilla009.vivara.platform.kernel.getOrNull
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.kernel.id.UuidV7
import io.github.adrianrevilla009.vivara.platform.kernel.paging.Cursor
import io.github.adrianrevilla009.vivara.platform.kernel.paging.Page
import io.github.adrianrevilla009.vivara.platform.kernel.paging.PageSize
import io.github.adrianrevilla009.vivara.platform.testing.security.TestTokenIssuer
import io.github.adrianrevilla009.vivara.reference.application.ItemQueries
import io.github.adrianrevilla009.vivara.reference.application.ItemView
import io.github.adrianrevilla009.vivara.reference.application.RegisterItemHandler
import io.github.adrianrevilla009.vivara.reference.domain.Item
import io.github.adrianrevilla009.vivara.reference.domain.ItemId
import io.github.adrianrevilla009.vivara.reference.domain.ItemName
import io.kotest.matchers.nulls.shouldNotBeNull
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
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import java.time.Instant

@SpringBootTest(classes = [ItemControllerTest.App::class])
@AutoConfigureMockMvc
class ItemControllerTest
    @Autowired
    constructor(
        private val mvc: MockMvc,
        private val register: RegisterItemHandler,
        private val queries: ItemQueries,
    ) {
        @EnableAutoConfiguration(
            exclude = [KafkaAutoConfiguration::class],
            excludeName = ["io.github.adrianrevilla009.vivara.platform.messaging.MessagingAutoConfiguration"],
        )
        @Import(ItemController::class)
        class App {
            @Bean
            fun register() = mockk<RegisterItemHandler>()

            @Bean
            fun queries() = mockk<ItemQueries>()
        }

        private val tenant = TenantId.new()
        private val user = UuidV7.generate()
        private val id = ItemId(UuidV7.generate())
        private val registeredAt = Instant.parse("2026-01-01T10:00:00.123Z")

        @BeforeEach
        fun reset() = clearAllMocks()

        private fun call(request: MockHttpServletRequestBuilder): MockHttpServletResponse =
            mvc
                .perform(request.header("Authorization", "Bearer ${issuer.token("$tenant", "$user")}"))
                .andReturn()
                .response

        private fun registration(
            body: String,
            key: String? = "a-valid-key",
        ) = post("/v1/items").contentType(MediaType.APPLICATION_JSON).content(body).apply {
            key?.let { header("Idempotency-Key", it) }
        }

        @Test
        fun `registering answers 201 with the id and its location`() {
            every { register.handle(any(), any()) } returns Outcome.success(id)

            val response = call(registration("""{"name":" Mat "}"""))

            response.status shouldBe 201
            response.getHeader("Location") shouldBe "/v1/items/$id"
            response.contentAsString shouldBe """{"id":"$id"}"""
            verify {
                register.handle(
                    match { it.tenantId == tenant && it.actor is Actor.User },
                    match { it.name.value == "Mat" && it.key.value == "a-valid-key" },
                )
            }
        }

        @Test
        fun `a reused key is a conflict`() {
            every { register.handle(any(), any()) } returns Outcome.failure(KeyReused)

            val response = call(registration("""{"name":"Mat"}"""))

            response.status shouldBe 409
            response.contentAsString shouldContain "platform.idempotency-key-reused"
        }

        @ParameterizedTest
        @ValueSource(strings = ["{}", """{"name":null}""", """{"name":"  "}""", """{"name":"a\u0001"}"""])
        fun `a bad name is a validation problem that points at the field`(body: String) {
            val response = call(registration(body))

            response.status shouldBe 422
            response.contentType shouldBe "application/problem+json"
            response.contentAsString shouldContain """"pointer":"/name""""
        }

        @Test
        fun `a name that is too long is refused`() {
            call(registration("""{"name":"${"x".repeat(121)}"}""")).contentAsString shouldContain "at most 120"
        }

        @Test
        fun `the idempotency key is required and has a format`() {
            call(registration("""{"name":"Mat"}""", key = null)).status shouldBe 400
            call(registration("""{"name":"Mat"}""", key = "short")).status shouldBe 400
        }

        @Test
        fun `an item is found by id or is a 404`() {
            val name = ItemName.of("Mat").getOrNull().shouldNotBeNull()
            every { queries.find(any(), id) } returns Item(id, tenant, name, registeredAt)
            every { queries.find(any(), neq(id)) } returns null

            call(get("/v1/items/$id")).contentAsString shouldBe
                """{"id":"$id","name":"Mat","registeredAt":"2026-01-01T10:00:00.123Z"}"""
            call(get("/v1/items/${UuidV7.generate()}")).status shouldBe 404
        }

        @Test
        fun `the list passes cursor and limit and returns the next cursor`() {
            every { queries.newest(any(), id, PageSize(1)) } returns
                Page(listOf(ItemView(id, "Mat", registeredAt)), Cursor("$id"))
            every { queries.newest(any(), null, PageSize.DEFAULT) } returns Page(emptyList(), null)

            call(get("/v1/items?cursor=$id&limit=1")).contentAsString shouldBe
                """{"items":[{"id":"$id","name":"Mat","registeredAt":"2026-01-01T10:00:00.123Z"}],"next":"$id"}"""
            call(get("/v1/items")).contentAsString shouldBe """{"items":[],"next":null}"""
        }

        @ParameterizedTest
        @CsvSource("/v1/items/7", "/v1/items?cursor=7", "/v1/items?limit=0", "/v1/items?limit=201", "/v1/items?limit=x")
        fun `malformed parameters are 400 problems`(path: String) {
            val response = call(get(path))

            response.status shouldBe 400
            response.contentAsString shouldContain "platform.invalid-request"
        }

        @Test
        fun `every operation needs a token`() {
            mvc
                .perform(get("/v1/items"))
                .andReturn()
                .response.status shouldBe 401
        }

        companion object {
            private val issuer = TestTokenIssuer()

            @JvmStatic
            @DynamicPropertySource
            fun properties(registry: DynamicPropertyRegistry) =
                issuer.register { name, value -> registry.add(name, value) }
        }
    }
