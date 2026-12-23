package io.github.adrianrevilla009.vivara.notification.adapters.inbound

import io.github.adrianrevilla009.vivara.notification.application.Failure
import io.github.adrianrevilla009.vivara.notification.application.KeepContacts
import io.github.adrianrevilla009.vivara.notification.application.OperateMessages
import io.github.adrianrevilla009.vivara.notification.application.Refusal
import io.github.adrianrevilla009.vivara.notification.domain.BookingId
import io.github.adrianrevilla009.vivara.notification.domain.Channel
import io.github.adrianrevilla009.vivara.notification.domain.ClassFacts
import io.github.adrianrevilla009.vivara.notification.domain.EmailAddress
import io.github.adrianrevilla009.vivara.notification.domain.Kind
import io.github.adrianrevilla009.vivara.notification.domain.Language
import io.github.adrianrevilla009.vivara.notification.domain.Message
import io.github.adrianrevilla009.vivara.notification.domain.MessageId
import io.github.adrianrevilla009.vivara.notification.domain.Preferences
import io.github.adrianrevilla009.vivara.notification.domain.QuietHours
import io.github.adrianrevilla009.vivara.notification.domain.Reader
import io.github.adrianrevilla009.vivara.platform.kernel.Outcome
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.kernel.id.UuidV7
import io.github.adrianrevilla009.vivara.platform.testing.security.TestTokenIssuer
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.mockk.clearAllMocks
import io.mockk.every
import io.mockk.justRun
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
import org.springframework.mock.web.MockHttpServletResponse
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request
import java.time.Duration
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.Base64

@SpringBootTest(classes = [ControllersTest.App::class])
@AutoConfigureMockMvc
class ControllersTest
    @Autowired
    constructor(
        private val mvc: MockMvc,
        private val keep: KeepContacts,
        private val operate: OperateMessages,
    ) {
        @EnableAutoConfiguration(
            exclude = [KafkaAutoConfiguration::class],
            excludeName = ["io.github.adrianrevilla009.vivara.platform.messaging.MessagingAutoConfiguration"],
        )
        @Import(ContactController::class, RootMessageController::class)
        class App {
            @Bean
            fun keep() = mockk<KeepContacts>()

            @Bean
            fun operate() = mockk<OperateMessages>()

            @Bean
            fun push() = PushSettings("the-key", setOf("push.example.com"))
        }

        private val reader = Reader(TenantId.new(), ActorId.new())
        private val id = UuidV7.generate()
        private val madrid = ZoneId.of("Europe/Madrid")

        @BeforeEach
        fun reset() = clearAllMocks()

        private fun call(
            method: String,
            path: String,
            body: String? = null,
            verified: Boolean = true,
        ): MockHttpServletResponse {
            val claims = mapOf("email" to "ana@example.com", "email_verified" to verified)
            val token =
                if ("/root/" in path) {
                    root.token(null, "${reader.person}")
                } else {
                    issuer.token("${reader.tenant}", "${reader.person}", claims)
                }
            val call = request(HttpMethod.valueOf(method), path).header("Authorization", "Bearer $token")
            body?.let { call.contentType(MediaType.APPLICATION_JSON).content(it) }
            return mvc.perform(call).andReturn().response
        }

        @Test
        fun `the address comes from the token, and only a verified one`() {
            justRun { keep.introduce(any(), any(), any(), any()) }
            val body = """{"language":"es","timeZone":"Europe/Madrid","email":"other@example.com"}"""

            call("PUT", "/v1/me/contact", body).status shouldBe 204
            verify { keep.introduce(reader, EmailAddress("ana@example.com"), Language.SPANISH, madrid) }
            call("PUT", "/v1/me/contact", body, verified = false).status shouldBe 204
            verify { keep.introduce(reader, null, Language.SPANISH, madrid) }
        }

        @ParameterizedTest
        @CsvSource(
            delimiter = '|',
            value = [
                "/v1/me/contact | {\"language\":\"fr\",\"timeZone\":\"Europe/Madrid\"} | /language",
                "/v1/me/contact | {\"language\":\"es\",\"timeZone\":\"+02:00\"} | /timeZone",
                "/v1/me/preferences | {\"push\":true,\"remindHoursBefore\":24} | /email",
                "/v1/me/preferences | {\"email\":true,\"remindHoursBefore\":24} | /push",
                "/v1/me/preferences | {\"email\":true,\"push\":true,\"remindHoursBefore\":73} | /remindHoursBefore",
                "/v1/me/preferences | {\"remindHoursBefore\":1,\"quietHours\":{\"from\":\"x\"}} | /quietHours/from",
                "/v1/me/preferences | {\"quietHours\":{\"from\":\"22:00\",\"to\":\"22:00\"}} | /quietHours/to",
                "/v1/me/push-subscriptions | {} | /endpoint",
                "/v1/me/push-subscriptions | {\"endpoint\":\"https://push.example.com/a\"} | /keys/p256dh",
            ],
        )
        fun `a wrong field is pointed at`(
            path: String,
            body: String,
            pointer: String,
        ) {
            val answer = call("PUT", path, body)

            answer.status shouldBe 422
            answer.contentAsString shouldContain "\"$pointer\""
        }

        @Test
        fun `preferences are read and changed`() {
            every { keep.preferences(reader) } returns Preferences()
            val night = QuietHours(LocalTime.of(23, 0), LocalTime.of(7, 30))
            every { keep.prefer(reader, Preferences(false, true, night, Duration.ofHours(3))) } returns
                Outcome.success(Unit)
            every { keep.prefer(reader, Preferences(quiet = null)) } returns Outcome.failure(Refusal.UNKNOWN_PERSON)

            call("GET", "/v1/me/preferences").contentAsString shouldBe
                """{"email":true,"push":true,"quietHours":{"from":"22:00","to":"08:00"},"remindHoursBefore":24}"""
            val chosen =
                """{"email":false,"push":true,"quietHours":{"from":"23:00","to":"07:30"},"remindHoursBefore":3}"""
            call("PUT", "/v1/me/preferences", chosen).status shouldBe 204
            val awake = """{"email":true,"push":true,"quietHours":null,"remindHoursBefore":24}"""
            call("PUT", "/v1/me/preferences", awake).contentAsString shouldContain "notification.unknown-contact"
        }

        @Test
        fun `browsers subscribe with a known push service only`() {
            val text = Base64.getUrlEncoder().withoutPadding()
            val keys =
                """"keys":{"p256dh":"${text.encodeToString(ByteArray(65) { 4 })}",""" +
                    """"auth":"${text.encodeToString(ByteArray(16))}"}"""

            fun subscribe(host: String) =
                call(
                    "PUT",
                    "/v1/me/push-subscriptions",
                    """{"endpoint":"https://$host/a","expirationTime":null,$keys}""",
                )
            every { keep.subscribe(reader, any()) } returns Outcome.success(id)
            justRun { keep.unsubscribe(reader, id) }

            call("GET", "/v1/push-key").contentAsString shouldBe """{"publicKey":"the-key"}"""
            subscribe("push.example.com").contentAsString shouldBe """{"id":"$id"}"""
            subscribe("vivara-rw.vivara-postgres.svc").status shouldBe 422
            every { keep.subscribe(reader, any()) } returns Outcome.failure(Refusal.TOO_MANY)
            subscribe("push.example.com").contentAsString shouldContain "notification.too-many-browsers"
            call("DELETE", "/v1/me/push-subscriptions/$id").status shouldBe 204
        }

        @Test
        fun `operators see what failed, without the person`() {
            val start = Instant.parse("2026-06-10T16:00:00Z")
            val about = ClassFacts("Yoga", "Centro", ZoneOffset.UTC, start)
            val message =
                Message(MessageId(id), reader, BookingId(id), Kind.REMINDER, Channel.EMAIL, about, start, attempts = 5)
            every { operate.failed(any(), null, 1) } returns listOf(Failure(message, "busy"))
            every { operate.retry(any(), MessageId(id)) } returnsMany
                listOf(Outcome.success(Unit), Outcome.failure(Refusal.NOT_FOUND))

            call("GET", "/v1/root/failed-messages?limit=1").contentAsString shouldBe
                """{"items":[{"id":"$id","tenantId":"${reader.tenant}","kind":"REMINDER","channel":"EMAIL",""" +
                """"dueAt":"$start","expiresAt":"$start","attempts":5,"reason":"busy"}],"next":"$id"}"""
            call("GET", "/v1/root/failed-messages?limit=0").status shouldBe 400
            call("POST", "/v1/root/failed-messages/$id/retry").status shouldBe 204
            call("POST", "/v1/root/failed-messages/$id/retry").status shouldBe 404
        }

        companion object {
            private val issuer = TestTokenIssuer()
            private val root = TestTokenIssuer("https://auth.test/realms/root")

            @JvmStatic
            @DynamicPropertySource
            fun properties(registry: DynamicPropertyRegistry) {
                issuer.register { name, value -> registry.add(name, value) }
                root.registerRoot { name, value -> registry.add(name, value) }
            }

            @JvmStatic
            @AfterAll
            fun close() {
                issuer.close()
                root.close()
            }
        }
    }
