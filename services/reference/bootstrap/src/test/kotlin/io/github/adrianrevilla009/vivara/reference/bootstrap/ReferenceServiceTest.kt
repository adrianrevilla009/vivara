package io.github.adrianrevilla009.vivara.reference.bootstrap

import io.github.adrianrevilla009.vivara.platform.testing.containers.OutboxRelay
import io.github.adrianrevilla009.vivara.platform.testing.containers.TestKafka
import io.github.adrianrevilla009.vivara.platform.testing.containers.TestPostgres
import io.github.adrianrevilla009.vivara.platform.testing.security.TestTokenIssuer
import io.github.adrianrevilla009.vivara.reference.adapters.inbound.ItemRegisteredListener
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import org.apache.kafka.clients.producer.ProducerRecord
import org.awaitility.kotlin.await
import org.awaitility.kotlin.untilAsserted
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.core.io.FileSystemResource
import org.springframework.http.MediaType
import org.springframework.kafka.core.KafkaTemplate
import org.springframework.mock.web.MockHttpServletResponse
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping
import org.yaml.snakeyaml.Yaml
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import java.time.Duration
import java.util.UUID

/** The whole service on real PostgreSQL and Kafka; [OutboxRelay] stands in for Debezium. */
@SpringBootTest(useMainMethod = SpringBootTest.UseMainMethod.ALWAYS)
@AutoConfigureMockMvc
class ReferenceServiceTest
    @Autowired
    constructor(
        private val mvc: MockMvc,
        private val template: KafkaTemplate<String, String>,
        @Qualifier("requestMappingHandlerMapping") private val mappings: RequestMappingHandlerMapping,
    ) {
        private val tenant = UUID.randomUUID().toString()
        private val user = UUID.randomUUID().toString()

        private fun MockHttpServletResponse.json(): JsonNode = JsonMapper().readTree(contentAsString)

        private fun call(
            request: MockHttpServletRequestBuilder,
            tenant: String = this.tenant,
        ): MockHttpServletResponse =
            mvc
                .perform(request.header("Authorization", "Bearer ${issuer.token(tenant, user)}"))
                .andReturn()
                .response

        private fun register(
            name: String,
            key: String = UUID.randomUUID().toString(),
        ) = call(
            post("/v1/items")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"name":"$name"}""")
                .header("Idempotency-Key", key),
        )

        private fun listed(tenant: String = this.tenant) =
            call(get("/v1/items"), tenant).json()["items"].values().map { it["name"].asString() }

        @Test
        fun `an item travels from the API through the outbox and Kafka to the read model`() {
            val id = register("Mat").json()["id"].asString()

            call(get("/v1/items/$id")).json()["name"].asString() shouldBe "Mat"
            listed().shouldBeEmpty()

            relay.forward() shouldBe 1
            eventually { listed() shouldContainExactly listOf("Mat") }

            val stranger = UUID.randomUUID().toString()
            listed(stranger).shouldBeEmpty()
            call(get("/v1/items/$id"), stranger).status shouldBe 404
        }

        @Test
        fun `a retried request creates one item and one event`() {
            val key = UUID.randomUUID().toString()

            register("Ball", key).json()["id"] shouldBe register("Ball", key).json()["id"]
            register("Other", key).status shouldBe 409

            relay.forward() shouldBe 1
        }

        @Test
        fun `a poison message does not stop the projection`() {
            // One key, one partition: the good event waits behind the poison.
            template.send(ProducerRecord(ItemRegisteredListener.TOPIC, "poison", "not an event")).get()

            register("After the poison")
            relay.forward(key = "poison")

            eventually { listed() shouldContainExactly listOf("After the poison") }
        }

        @Test
        fun `the service offers exactly the operations of its contract`() {
            val paths =
                FileSystemResource("../../../contracts/openapi/reference/v1.yaml")
                    .inputStream
                    .use { Yaml().load<Map<String, Map<String, Map<String, Any>>>>(it) }["paths"]
                    .orEmpty()
            val documented =
                paths.flatMap { (path, operations) ->
                    operations.keys.filter { it in METHODS }.map { "${it.uppercase()} $path" }
                }
            val offered =
                mappings.handlerMethods
                    .filterValues { it.beanType.packageName.startsWith("io.github.adrianrevilla009.vivara.reference") }
                    .keys
                    .flatMap { info ->
                        info.methodsCondition.methods.flatMap { m -> info.patternValues.map { "$m $it" } }
                    }

            offered.sorted() shouldBe documented.sorted()
        }

        @Test
        fun `health probes are public`() {
            listOf("liveness", "readiness").forEach {
                mvc
                    .perform(get("/actuator/health/$it"))
                    .andReturn()
                    .response.status shouldBe 200
            }
        }

        private fun eventually(assertion: () -> Unit) = await.atMost(Duration.ofSeconds(30)).untilAsserted(assertion)

        companion object {
            private val METHODS = setOf("get", "post", "put", "patch", "delete")
            private val issuer = TestTokenIssuer()
            private val relay = OutboxRelay()

            @JvmStatic
            @DynamicPropertySource
            fun properties(registry: DynamicPropertyRegistry) {
                listOf(TestPostgres::register, TestKafka::register, issuer::register).forEach { register ->
                    register { name, value -> registry.add(name, value) }
                }
            }

            @JvmStatic
            @AfterAll
            fun close() {
                relay.close()
                issuer.close()
            }
        }
    }
