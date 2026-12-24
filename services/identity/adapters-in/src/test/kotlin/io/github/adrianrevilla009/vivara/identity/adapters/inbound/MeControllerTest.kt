package io.github.adrianrevilla009.vivara.identity.adapters.inbound

import io.github.adrianrevilla009.vivara.identity.application.EraseAccounts
import io.github.adrianrevilla009.vivara.identity.application.ManagePeople
import io.github.adrianrevilla009.vivara.identity.application.Refusal
import io.github.adrianrevilla009.vivara.identity.domain.Consent
import io.github.adrianrevilla009.vivara.identity.domain.Decision
import io.github.adrianrevilla009.vivara.identity.domain.DecisionId
import io.github.adrianrevilla009.vivara.identity.domain.Purpose
import io.github.adrianrevilla009.vivara.identity.domain.TextVersion
import io.github.adrianrevilla009.vivara.platform.kernel.Outcome
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.UuidV7
import io.github.adrianrevilla009.vivara.platform.kernel.time.TimeSource
import io.github.adrianrevilla009.vivara.platform.testing.security.TestTokenIssuer
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.jupiter.api.Test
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
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put
import java.time.Instant

@SpringBootTest(classes = [MeControllerTest.App::class])
@AutoConfigureMockMvc
class MeControllerTest
    @Autowired
    constructor(
        private val mvc: MockMvc,
        private val people: ManagePeople,
        private val accounts: EraseAccounts,
    ) {
        @EnableAutoConfiguration(
            exclude = [KafkaAutoConfiguration::class],
            excludeName = ["io.github.adrianrevilla009.vivara.platform.messaging.MessagingAutoConfiguration"],
        )
        @Import(MeController::class)
        class App {
            @Bean
            fun people() = mockk<ManagePeople>()

            @Bean
            fun accounts() = mockk<EraseAccounts>()

            @Bean
            fun time(): TimeSource = TimeSource.system()
        }

        private val ana = ActorId.new()

        private fun call(
            path: String,
            body: String = "{}",
            token: String? = issuer.token(null, "$ana"),
        ): MockHttpServletResponse =
            mvc
                .perform(
                    put(path).contentType(MediaType.APPLICATION_JSON).content(body).apply {
                        token?.let { header("Authorization", "Bearer $it") }
                    },
                ).andReturn()
                .response

        @Test
        fun `arriving shows where the person stands on each text`() {
            val at = Instant.parse("2026-01-01T10:00:00.123Z")
            val yes = Decision(DecisionId(UuidV7.generate()), ana, Purpose.TERMS, TextVersion(1), true, at)
            every { people.arrive(ana) } returns
                Outcome.success(listOf(Consent(Purpose.TERMS, yes), Consent(Purpose.MARKETING, null)))

            call("/v1/me").contentAsString shouldBe
                """{"id":"$ana","consents":[{"purpose":"TERMS","required":true,"currentVersion":1,"inForce":true,""" +
                """"decidedAt":"$at"},{"purpose":"MARKETING","required":false,"currentVersion":1,"inForce":false,""" +
                """"decidedAt":null}]}"""
            call("/v1/me", token = null).status shouldBe 401
        }

        @Test
        fun `a decision is stored, unless its text is not the current one`() {
            every { people.decide(ana, Purpose.TERMS, TextVersion(1), true) } returns Outcome.success(Unit)
            every { people.decide(ana, Purpose.TERMS, TextVersion(2), true) } returns
                Outcome.failure(Refusal.OUTDATED_TEXT)

            call("/v1/me/consents/TERMS", """{"version":1,"granted":true}""").status shouldBe 204
            val outdated = call("/v1/me/consents/TERMS", """{"version":2,"granted":true}""")
            outdated.status shouldBe 409
            outdated.contentAsString shouldContain "identity.outdated-text"
        }

        @Test
        fun `what is missing or unknown is pointed out`() {
            call("/v1/me/consents/COOKIES", """{"version":1,"granted":true}""").status shouldBe 404
            call("/v1/me/consents/TERMS", """{"granted":true}""").contentAsString shouldContain "/version"
            call("/v1/me/consents/TERMS", """{"version":0,"granted":true}""").status shouldBe 422
            call("/v1/me/consents/TERMS", """{"version":1}""").contentAsString shouldContain "/granted"
        }

        private fun erase(signedInAt: Instant?): MockHttpServletResponse {
            val claims = listOfNotNull(signedInAt?.let { "auth_time" to it.epochSecond }).toMap()
            val token = issuer.token(null, "$ana", claims)
            return mvc.perform(post("/v1/me/erasure").header("Authorization", "Bearer $token")).andReturn().response
        }

        @Test
        fun `only somebody who has just signed in deletes an account`() {
            every { accounts.request(ana) } returns Unit

            listOf(null, Instant.now().minusSeconds(660)).forEach {
                val refused = erase(it)
                refused.status shouldBe 403
                refused.contentAsString shouldContain "identity.login-too-old"
            }
            verify(exactly = 0) { accounts.request(any()) }

            erase(Instant.now().minusSeconds(60)).status shouldBe 202
            verify(exactly = 1) { accounts.request(ana) }
        }

        @Test
        fun `an account that is being deleted is refused`() {
            every { people.arrive(ana) } returns Outcome.failure(Refusal.ERASED)

            val refused = call("/v1/me")
            refused.status shouldBe 403
            refused.contentAsString shouldContain "identity.erased"
        }

        companion object {
            private val issuer = TestTokenIssuer()

            @JvmStatic
            @DynamicPropertySource
            fun properties(registry: DynamicPropertyRegistry) =
                issuer.register { name, value -> registry.add(name, value) }
        }
    }
