package io.github.adrianrevilla009.vivara.identity.bootstrap

import io.github.adrianrevilla009.vivara.platform.testing.containers.OutboxRelay
import io.github.adrianrevilla009.vivara.platform.testing.containers.TestKafka
import io.github.adrianrevilla009.vivara.platform.testing.containers.TestPostgres
import io.github.adrianrevilla009.vivara.platform.testing.security.TestTokenIssuer
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import org.awaitility.Awaitility.await
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.beans.factory.annotation.Value
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.http.MediaType
import org.springframework.mock.web.MockHttpServletResponse
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping
import org.yaml.snakeyaml.Yaml
import tools.jackson.databind.json.JsonMapper
import java.io.File
import java.time.Duration
import java.time.Instant
import java.util.UUID

@SpringBootTest(useMainMethod = SpringBootTest.UseMainMethod.ALWAYS)
@AutoConfigureMockMvc
class IdentityServiceTest
    @Autowired
    constructor(
        private val mvc: MockMvc,
        @Value("\${vivara.erasure.services}") private val asked: List<String>,
        @Qualifier("requestMappingHandlerMapping") private val mappings: RequestMappingHandlerMapping,
    ) {
        private fun call(
            person: UUID,
            path: String,
            body: String = "{}",
        ): MockHttpServletResponse =
            mvc
                .perform(
                    put(path)
                        .header("Authorization", "Bearer ${issuer.token(null, "$person")}")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body),
                ).andReturn()
                .response

        private fun inForce(person: UUID) =
            JsonMapper()
                .readTree(call(person, "/v1/me").contentAsString)["consents"]
                .values()
                .filter { it["inForce"].asBoolean() }
                .map { it["purpose"].asString() }

        @Test
        fun `a person arrives, agrees, changes their mind, and nobody else is affected`() {
            relay.forward()
            val (ana, ben) = UUID.randomUUID() to UUID.randomUUID()

            listOf("TERMS", "HEALTH_DATA").forEach {
                call(ana, "/v1/me/consents/$it", """{"version":1,"granted":true}""").status shouldBe 204
            }
            inForce(ana) shouldContainExactlyInAnyOrder listOf("TERMS", "HEALTH_DATA")
            inForce(ben) shouldBe emptyList()

            call(ana, "/v1/me/consents/HEALTH_DATA", """{"version":1,"granted":false}""").status shouldBe 204
            inForce(ana) shouldBe listOf("TERMS")
            // Two people registered, two times yes, one no.
            relay.forward() shouldBe 5
        }

        @Test
        fun `a person takes their data with them, and then nothing is left`() {
            val ana = UUID.randomUUID()
            call(ana, "/v1/me/consents/TERMS", """{"version":1,"granted":true}""").status shouldBe 204
            val token = issuer.token(null, "$ana", mapOf("auth_time" to Instant.now().epochSecond))

            fun export() =
                mvc
                    .perform(get("/v1/me/data").header("Authorization", "Bearer $token"))
                    .andReturn()
                    .response.contentAsString
            export() shouldContain """"purpose": "TERMS""""
            relay.forward()

            mvc
                .perform(post("/v1/me/erasure").header("Authorization", "Bearer $token"))
                .andReturn()
                .response.status shouldBe 202
            relay.forward() shouldBe 1

            await().atMost(Duration.ofSeconds(60)).untilAsserted {
                export() shouldBe """{"service":"identity","sections":{}}"""
            }
            call(ana, "/v1/me").status shouldBe 403
        }

        @Test
        fun `every service that holds something about people is asked to erase it`() {
            val holders =
                File("../../../contracts/openapi")
                    .listFiles { service -> "/v1/me/data:" in service.resolve("v1.yaml").readText() }
                    .map { it.name }
            // ADR 0017: the audit trail protects the centres and stays.
            asked shouldContainExactlyInAnyOrder holders - "audit"
        }

        @Test
        fun `the service offers exactly the operations of its contract`() {
            val document = File("../../../contracts/openapi/identity/v1.yaml").readText()
            val documented =
                Yaml()
                    .load<Map<String, Map<String, Map<String, Any>>>>(document)
                    .getValue("paths")
                    .flatMap { (path, operations) -> operations.keys.map { "${it.uppercase()} $path" } }
            val offered =
                mappings.handlerMethods
                    .filterValues { it.beanType.packageName.startsWith("io.github.adrianrevilla009.vivara") }
                    .keys
                    .flatMap { info ->
                        info.methodsCondition.methods.flatMap { m -> info.patternValues.map { "$m $it" } }
                    }

            offered shouldContainExactlyInAnyOrder documented
        }

        companion object {
            private val issuer = TestTokenIssuer()
            private val relay = OutboxRelay()

            @JvmStatic
            @DynamicPropertySource
            fun properties(registry: DynamicPropertyRegistry) =
                listOf(TestPostgres::register, TestKafka::register, issuer::register)
                    .forEach { register -> register { name, value -> registry.add(name, value) } }

            @JvmStatic
            @AfterAll
            fun close() {
                relay.close()
                issuer.close()
            }
        }
    }
