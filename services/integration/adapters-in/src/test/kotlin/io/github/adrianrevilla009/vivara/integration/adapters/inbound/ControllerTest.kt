package io.github.adrianrevilla009.vivara.integration.adapters.inbound

import io.github.adrianrevilla009.vivara.integration.application.ManageKeys
import io.github.adrianrevilla009.vivara.integration.application.ManageWebhooks
import io.github.adrianrevilla009.vivara.integration.application.NewKey
import io.github.adrianrevilla009.vivara.integration.application.NewWebhook
import io.github.adrianrevilla009.vivara.integration.application.Refusal
import io.github.adrianrevilla009.vivara.integration.application.SigningSecret
import io.github.adrianrevilla009.vivara.integration.domain.Address
import io.github.adrianrevilla009.vivara.integration.domain.ApiKey
import io.github.adrianrevilla009.vivara.integration.domain.ApiKeyId
import io.github.adrianrevilla009.vivara.integration.domain.Delivery
import io.github.adrianrevilla009.vivara.integration.domain.DeliveryId
import io.github.adrianrevilla009.vivara.integration.domain.DeliveryState
import io.github.adrianrevilla009.vivara.integration.domain.Grant
import io.github.adrianrevilla009.vivara.integration.domain.KeyName
import io.github.adrianrevilla009.vivara.integration.domain.News
import io.github.adrianrevilla009.vivara.integration.domain.Topic
import io.github.adrianrevilla009.vivara.integration.domain.Webhook
import io.github.adrianrevilla009.vivara.integration.domain.WebhookId
import io.github.adrianrevilla009.vivara.platform.idempotency.IdempotencyKey
import io.github.adrianrevilla009.vivara.platform.kernel.Outcome
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.testing.security.TestTokenIssuer
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.mockk.clearAllMocks
import io.mockk.confirmVerified
import io.mockk.every
import io.mockk.mockk
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.EnumSource
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.autoconfigure.EnableAutoConfiguration
import org.springframework.boot.kafka.autoconfigure.KafkaAutoConfiguration
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.http.HttpMethod
import org.springframework.http.MediaType
import org.springframework.mock.web.MockHttpServletResponse
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request
import java.time.Instant
import java.util.UUID

@SpringBootTest(classes = [ControllerTest.App::class])
@AutoConfigureMockMvc
class ControllerTest
    @Autowired
    constructor(
        private val mvc: MockMvc,
        private val keys: ManageKeys,
        private val webhooks: ManageWebhooks,
    ) {
        @EnableAutoConfiguration(
            exclude = [KafkaAutoConfiguration::class],
            excludeName = ["io.github.adrianrevilla009.vivara.platform.messaging.MessagingAutoConfiguration"],
        )
        @Import(IntegrationController::class)
        class App {
            @Bean
            fun keys() = mockk<ManageKeys>()

            @Bean
            fun webhooks() = mockk<ManageWebhooks>()
        }

        private val id = UUID.randomUUID()
        private val at = Instant.parse("2027-01-11T09:00:00Z")
        private val attempt = IdempotencyKey("a-valid-key")
        private val webhook =
            Webhook(WebhookId(id), Address.parse("https://a.com/b"), setOf(Topic.BOOKING, Topic.MEMBER), at)

        @BeforeEach
        fun reset() = clearAllMocks()

        private fun call(
            method: String,
            path: String,
            body: String? = null,
        ): MockHttpServletResponse {
            val call =
                request(HttpMethod.valueOf(method), path)
                    .header("Authorization", "Bearer ${issuer.token("${TenantId.new()}", "${UUID.randomUUID()}")}")
                    .header("Idempotency-Key", "$attempt")
            body?.let { call.contentType(MediaType.APPLICATION_JSON).content(it) }
            return mvc.perform(call).andReturn().response
        }

        @Test
        fun `keys are listed, made and ended`() {
            val key = ApiKey(ApiKeyId(id), KeyName("Website"), setOf(Grant.CREDITS_MANAGE, Grant.MEMBERS_READ), at)
            every { keys.all(any()) } returns Outcome.success(listOf(key))
            every { keys.create(any(), attempt, key.name, key.grants) } returns
                Outcome.success(NewKey(key.id, "s3cret"))
            every { keys.end(any(), key.id) } returns Outcome.success(Unit)

            call("GET", "/v1/api-keys").contentAsString shouldBe
                """{"items":[{"id":"$id","name":"Website","permissions":["members:read","credits:manage"],""" +
                """"createdAt":"2027-01-11T09:00:00Z"}]}"""
            val body = """{"name":"Website","permissions":["credits:manage","members:read"]}"""
            val made = call("POST", "/v1/api-keys", body)
            made.status shouldBe 201
            made.contentAsString shouldBe
                """{"id":"$id","clientId":"vivara-key-$id","clientSecret":"s3cret"}"""
            call("DELETE", "/v1/api-keys/$id").status shouldBe 204
        }

        @Test
        fun `webhooks are listed, added, switched on and removed`() {
            val secret = SigningSecret.generate()
            every { webhooks.all(any()) } returns Outcome.success(listOf(webhook.copy(failingSince = at, isOff = true)))
            every { webhooks.add(any(), attempt, webhook.address, webhook.topics) } returns
                Outcome.success(NewWebhook(webhook.id, secret))
            every { webhooks.switchOn(any(), webhook.id) } returns Outcome.success(Unit)
            every { webhooks.remove(any(), webhook.id) } returns Outcome.success(Unit)

            call("GET", "/v1/webhooks").contentAsString shouldBe
                """{"items":[{"id":"$id","url":"https://a.com/b","events":["member.changed","booking.changed"],""" +
                """"createdAt":"2027-01-11T09:00:00Z","failingSince":"2027-01-11T09:00:00Z","on":false}]}"""
            val body = """{"url":"https://a.com/b","events":["booking.changed","member.changed"]}"""
            call("POST", "/v1/webhooks", body).contentAsString shouldBe """{"id":"$id","secret":"${secret.value}"}"""
            call("POST", "/v1/webhooks/$id/activation").status shouldBe 204
            call("DELETE", "/v1/webhooks/$id").status shouldBe 204
        }

        @Test
        fun `what was sent is listed and sent again`() {
            val news = News(UUID.randomUUID(), Topic.MEMBER, "{}", emptySet())
            val waiting = Delivery(DeliveryId(id), webhook.id, news, at, at, attempts = 1, outcome = "HTTP 500")
            val failed = waiting.copy(state = DeliveryState.FAILED)
            every { webhooks.deliveries(any(), webhook.id) } returns Outcome.success(listOf(waiting, failed))
            every { webhooks.sendAgain(any(), waiting.id) } returns Outcome.success(Unit)

            fun shown(
                state: String,
                next: String,
            ) = """{"id":"$id","eventId":"${news.event}","event":"member.changed","state":"$state","attempts":1,""" +
                """"outcome":"HTTP 500","createdAt":"2027-01-11T09:00:00Z","nextAt":$next}"""
            call("GET", "/v1/webhooks/$id/deliveries").contentAsString shouldBe
                """{"items":[${shown("PENDING", "\"2027-01-11T09:00:00Z\"")},${shown("FAILED", "null")}]}"""
            call("POST", "/v1/deliveries/$id/redelivery").status shouldBe 202
        }

        @ParameterizedTest
        @CsvSource(
            delimiter = '|',
            quoteCharacter = '~',
            value = [
                """/v1/api-keys | {"name":" ","permissions":["members:read"]} | /name""",
                """/v1/api-keys | {"permissions":["members:read"]} | /name""",
                """/v1/api-keys | {"name":"A","permissions":[]} | /permissions""",
                """/v1/api-keys | {"name":"A","permissions":["root:all"]} | /permissions""",
                """/v1/webhooks | {"url":"a b","events":["member.changed"]} | /url""",
                """/v1/webhooks | {"url":"ftp://a.com","events":["member.changed"]} | /url""",
                """/v1/webhooks | {"url":"https://a.com","events":["all"]} | /events""",
                """/v1/webhooks | {"url":"https://a.com"} | /events""",
            ],
        )
        fun `a wrong field is named`(
            path: String,
            body: String,
            field: String,
        ) {
            val answer = call("POST", path, body)
            answer.status shouldBe 422
            answer.contentAsString shouldContain "\"$field\""
            confirmVerified(keys, webhooks)
        }

        @ParameterizedTest
        @EnumSource(Refusal::class)
        fun `a refusal is a problem with the status that fits`(refusal: Refusal) {
            every { webhooks.remove(any(), any()) } returns Outcome.failure(refusal)
            val answer = call("DELETE", "/v1/webhooks/$id")
            answer.status shouldBe
                when (refusal) {
                    Refusal.NOT_ALLOWED -> 403
                    Refusal.NOT_FOUND -> 404
                    Refusal.NOT_SECURE -> 422
                    Refusal.KEY_REUSED, Refusal.TOO_MANY, Refusal.IS_OFF -> 409
                }
            answer.contentType shouldBe "application/problem+json"
            call("DELETE", "/v1/webhooks/one").status shouldBe 400
        }

        companion object {
            private val issuer = TestTokenIssuer()

            @JvmStatic
            @DynamicPropertySource
            fun properties(registry: DynamicPropertyRegistry) =
                issuer.register { name, value -> registry.add(name, value) }
        }
    }
